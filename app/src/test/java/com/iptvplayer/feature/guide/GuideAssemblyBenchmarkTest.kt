package com.iptvplayer.feature.guide

import com.iptvplayer.core.common.EpgOffset
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.repo.RecordingScheduleRepository
import com.iptvplayer.core.work.RecordingScheduler
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.awaitCondition
import com.iptvplayer.testsupport.callOnClearedForTest
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Characterises the CPU half of [GuideViewModel.load]: the assembly that turns
 * one day of guide rows into [GuideRow]s (channel grouping, per-channel offset
 * shift and [guideSlots]).
 *
 * The measurement itself is plain JVM work over a synthetic fixture that
 * mirrors what the DAO returns (500 channels x 40 programmes, interleaved and
 * ordered by `startUtc`); no Room, no device. The Robolectric runner is only
 * needed by the cancellation pin at the bottom, which drives the real
 * [GuideViewModel] over the in-memory test stack.
 *
 * Two warmups and five samples per variant; median and sample variance are
 * printed as `GUIDE_ASSEMBLY ...` lines and never asserted: timings are
 * evidence for a decision, not a build gate.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GuideAssemblyBenchmarkTest {

    private val windowStart = 1_767_225_600_000L // 2026-01-01T00:00Z
    private val windowEnd = windowStart + DAY_MS

    private data class Fixture(val channels: List<Stream>, val programmes: List<EpgProgram>)

    private data class Timing(
        val label: String,
        val samplesMs: List<Double>,
        val medianMs: Double,
        val varianceMs2: Double,
    )

    @Test
    fun `assembly over one realistic guide day is measured and the sort is redundant`() {
        val (channels, programmes) = fixture()

        val withSort = measure("assembly with guideSlots sort") {
            assemble(channels, programmes, sortSlots = true)
        }
        val withoutSort = measure("assembly without the sort") {
            assemble(channels, programmes, sortSlots = false)
        }
        val groups = programmes.groupBy { it.xmltvChannelId }
        val sortOnly = measure("per-row sortedBy only") {
            sortSink = groups.values.sumOf { group -> group.sortedBy { it.startUtc }.size }
        }

        // Dropping the sort is only allowed because the input is already ordered:
        // the exact list the DAO returns, after the offset shift, equals its sort.
        channels.forEach { channel ->
            val shifted = EpgOffset.shift(
                groups[channel.epgKey].orEmpty(),
                channel.epgOffsetMinutes,
            )
            assertEquals("order of ${channel.epgKey}", shifted, shifted.sortedBy { it.startUtc })
        }
        // And the assembled rows are identical cell by cell, not just ordered.
        assertEquals(
            assemble(channels, programmes, sortSlots = true),
            assemble(channels, programmes, sortSlots = false),
        )

        listOf(withSort, withoutSort, sortOnly).forEach(::report)

        val rows = assemble(channels, programmes, sortSlots = true)
        assertEquals(CHANNELS, rows.size)
        assertTrue(rows.all { row ->
            row.slots.isNotEmpty() &&
                row.slots.first().startUtc == windowStart &&
                row.slots.last().endUtc == windowEnd
        })
        assertTrue(sortSink > 0)
    }

    /**
     * A load superseded while it is still waiting for its guide query must
     * never publish its rows: switching playlists twice leaves only the last
     * playlist's channel in the grid, and the state stops loading.
     */
    @Test
    fun `a superseded guide load never publishes its rows`() = runBlocking {
        val stack = TestStack()
        var viewModel: GuideViewModel? = null
        try {
            // The first load has no playlist yet, so it settles with no rows.
            viewModel = guideViewModel(stack)
            assertTrue(awaitCondition { !viewModel.state.value.loading })

            val playlistA = stack.db.playlistDao().insert(
                Playlist(name = "a", type = PlaylistType.M3U, url = "http://host/a.m3u"),
            )
            val playlistB = stack.db.playlistDao().insert(
                Playlist(name = "b", type = PlaylistType.M3U, url = "http://host/b.m3u"),
            )
            val channelA = insertChannel(stack, playlistA, "ch-a")
            val channelB = insertChannel(stack, playlistB, "ch-b")
            val now = System.currentTimeMillis()
            stack.db.epgDao().insertPrograms(
                listOf(
                    EpgProgram(
                        playlistId = playlistA,
                        xmltvChannelId = channelA.epgKey!!,
                        title = "A show",
                        startUtc = now - 600_000L,
                        endUtc = now + 3_600_000L,
                    ),
                    EpgProgram(
                        playlistId = playlistB,
                        xmltvChannelId = channelB.epgKey!!,
                        title = "B show",
                        startUtc = now - 600_000L,
                        endUtc = now + 3_600_000L,
                    ),
                ),
            )

            // Hold every Room call so the first load is in flight, not finished,
            // when the second playlist supersedes it.
            stack.queryExecutor.close()
            viewModel.selectPlaylist(playlistA)
            assertTrue(awaitCondition { viewModel.state.value.loading })
            viewModel.selectPlaylist(playlistB)
            stack.queryExecutor.open()

            assertTrue(
                "the final guide never loaded",
                awaitCondition { !viewModel.state.value.loading && viewModel.state.value.rows.isNotEmpty() },
            )
            assertEquals(
                "a superseded load published its rows",
                listOf(channelB.id),
                viewModel.state.value.rows.map { it.stream.id },
            )
        } finally {
            stack.queryExecutor.open()
            viewModel?.callOnClearedForTest()
            stack.close()
        }
    }

    // --- fixture and measurement -------------------------------------------------

    private fun fixture(): Fixture {
        val channels = (0 until CHANNELS).map { index ->
            Stream(
                id = index + 1L,
                playlistId = PLAYLIST_ID,
                kind = StreamKind.LIVE,
                uid = "live:$index",
                name = "Channel $index",
                streamUrl = "http://127.0.0.1:1/$index.ts",
                epgKey = "ch$index",
                sortIndex = index,
                // Real guides are a few channels off the provider clock.
                epgOffsetMinutes = ((index % 5) - 2) * 30,
            )
        }
        val programmes = buildList {
            for (channel in 0 until CHANNELS) {
                for (slot in 0 until PROGRAMMES_PER_CHANNEL) {
                    val start = windowStart + slot * SLOT_MS
                    add(
                        EpgProgram(
                            playlistId = PLAYLIST_ID,
                            xmltvChannelId = "ch$channel",
                            title = "Channel $channel show $slot",
                            startUtc = start,
                            endUtc = start + SLOT_MS,
                        ),
                    )
                }
            }
        }.sortedBy { it.startUtc } // what ORDER BY startUtc returns
        return Fixture(channels, programmes)
    }

    private fun assemble(
        channels: List<Stream>,
        programmes: List<EpgProgram>,
        sortSlots: Boolean,
    ): List<GuideRow> {
        val byChannel = programmes.groupBy { it.xmltvChannelId }
        return channels.mapNotNull { channel ->
            val shifted = EpgOffset.shift(byChannel[channel.epgKey].orEmpty(), channel.epgOffsetMinutes)
            if (shifted.isEmpty()) {
                null
            } else {
                GuideRow(
                    stream = channel,
                    slots = if (sortSlots) {
                        guideSlots(shifted, windowStart, windowEnd)
                    } else {
                        guideSlotsOrdered(shifted, windowStart, windowEnd)
                    },
                )
            }
        }
    }

    /**
     * The body of [guideSlots] without the sort: the candidate under
     * measurement. Kept here on purpose, so the production function keeps its
     * contract for every caller while the benchmark decides whether the sort
     * is worth dropping on the already ordered guide path.
     */
    private fun guideSlotsOrdered(
        programs: List<EpgProgram>,
        windowStart: Long,
        windowEnd: Long,
    ): List<GuideSlot> {
        if (windowEnd <= windowStart) return emptyList()
        val slots = ArrayList<GuideSlot>(programs.size + 2)
        var cursor = windowStart
        programs.forEach { program ->
            val start = program.startUtc.coerceIn(windowStart, windowEnd)
            val end = program.endUtc.coerceIn(windowStart, windowEnd)
            if (end <= start || end <= cursor) return@forEach
            if (start > cursor) slots += GuideSlot(null, cursor, start)
            val cellStart = maxOf(start, cursor)
            slots += GuideSlot(program, cellStart, end)
            cursor = end
        }
        if (cursor < windowEnd) slots += GuideSlot(null, cursor, windowEnd)
        return slots
    }

    private var sortSink = 0

    private fun measure(label: String, block: () -> Unit): Timing {
        repeat(WARMUPS) { block() }
        val samples = ArrayList<Double>(SAMPLES)
        repeat(SAMPLES) {
            val start = System.nanoTime()
            block()
            samples += (System.nanoTime() - start) / 1_000_000.0
        }
        val mean = samples.average()
        val median = samples.sorted()[samples.size / 2]
        val variance = samples.sumOf { (it - mean) * (it - mean) } / (samples.size - 1)
        return Timing(label, samples, median, variance)
    }

    private fun report(timing: Timing) {
        println(
            String.format(
                Locale.US,
                "GUIDE_ASSEMBLY %s: median=%.3f ms variance=%.3f ms^2 samples=%s",
                timing.label,
                timing.medianMs,
                timing.varianceMs2,
                timing.samplesMs.joinToString(prefix = "[", postfix = "]") {
                    String.format(Locale.US, "%.3f", it)
                },
            ),
        )
    }

    // --- view model wiring for the cancellation pin ------------------------------

    private fun guideViewModel(stack: TestStack) = GuideViewModel(
        catalog = stack.catalog,
        playlists = stack.playlists,
        epg = stack.epg,
        reminderRepo = stack.reminders,
        recordingSchedule = RecordingScheduleRepository(
            stack.db,
            RecordingScheduler(stack.context),
        ),
        settings = stack.settings,
        parentalGate = stack.parentalGate,
    )

    private suspend fun insertChannel(stack: TestStack, playlistId: Long, epgKey: String): Stream {
        stack.db.catalogDao().insertStreams(
            listOf(
                Stream(
                    playlistId = playlistId,
                    kind = StreamKind.LIVE,
                    uid = epgKey,
                    name = epgKey,
                    streamUrl = "http://127.0.0.1:1/$epgKey.ts",
                    epgKey = epgKey,
                ),
            ),
        )
        return stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE).single()
    }

    private companion object {
        const val PLAYLIST_ID = 1L
        const val CHANNELS = 500
        const val PROGRAMMES_PER_CHANNEL = 40
        const val WARMUPS = 2
        const val SAMPLES = 5
        const val DAY_MS = 86_400_000L
        const val SLOT_MS = DAY_MS / PROGRAMMES_PER_CHANNEL
    }
}
