package com.iptvplayer.feature.live

import android.os.Looper
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Favourite
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.awaitCondition
import com.iptvplayer.testsupport.callOnClearedForTest
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Characterises the Live home update path: an EPG-only emission (a programme
 * change that does not touch profile, filters, parental state or favourites)
 * must keep the now-playing timing trigger but must not repeat the resume
 * lookup or the favourite paging.
 *
 * The dataset is a synthetic local Room catalogue: several playlists, a big
 * stream table, favourites spread across the playlists, a seeded guide and one
 * target future programme whose title is replaced on every measured tick. SQL
 * counts come from Room's query callback in [TestStack]; latency is measured
 * end to end from just before the guide write until the home state shows the
 * new title (polling the paused main looper every millisecond).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveHomeBenchmarkTest {

    private lateinit var stack: TestStack
    private val scopes = mutableListOf<CoroutineScope>()
    private lateinit var viewModel: LiveTvViewModel

    @Before
    fun setUp() {
        stack = TestStack(countQueries = true)
    }

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
        scopes.clear()
        stack.close()
    }

    private fun viewModel() = LiveTvViewModel(
        catalog = stack.catalog,
        playlists = stack.playlists,
        epg = stack.epg,
        favourites = stack.favourites,
        streamSources = stack.streamSources,
        streamStats = stack.streamStats,
        parentalGate = stack.parentalGate,
        tvHome = stack.tvHome,
        settings = stack.settings,
        catalogDao = stack.catalogDao,
        playerFactory = stack.playerFactory,
        playbackSession = stack.playbackSession,
    )

    private fun collectHome() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scopes += scope
        scope.launch { viewModel.home.collect {} }
    }

    private class HomeFixture(
        val playlistIds: List<Long>,
        val favourites: List<Stream>,
        val resume: Stream,
        val targetStartUtc: Long,
        val targetPlaylistId: Long,
        val targetEpgKey: String,
    )

    /**
     * Several playlists with [streamsPerPlaylist] channels each, favourites in
     * every playlist, a resume target and a guide: now playing for a slice of
     * the catalogue plus one future target programme that each tick replaces.
     */
    private fun seedHome(streamsPerPlaylist: Int): HomeFixture {
        val now = System.currentTimeMillis()
        return runBlocking {
            val playlistIds = (0 until PLAYLISTS).map {
                stack.db.playlistDao().insert(
                    Playlist(name = "p$it", type = PlaylistType.M3U, url = "http://host/$it.m3u"),
                )
            }
            var nextId = 1_000L
            val allStreams = mutableListOf<Stream>()
            for ((index, playlistId) in playlistIds.withIndex()) {
                val rows = (0 until streamsPerPlaylist).map { i ->
                    Stream(
                        id = nextId++,
                        playlistId = playlistId,
                        kind = StreamKind.LIVE,
                        uid = "live:$index-$i",
                        name = "Channel $index-$i",
                        streamUrl = "http://example.invalid/$index/$i.ts",
                        epgKey = "epg-$index-$i",
                        manualNumber = i,
                        providerOrder = i.toLong(),
                    )
                }
                allStreams += rows
            }
            allStreams.chunked(500).forEach { stack.db.catalogDao().insertStreams(it) }

            val favourites = playlistIds.flatMap { playlistId ->
                allStreams.filter { it.playlistId == playlistId }.take(FAVOURITES_PER_PLAYLIST)
            }
            favourites.forEach {
                stack.db.favouriteDao().insert(
                    Favourite(playlistId = it.playlistId, uid = it.uid, kind = StreamKind.LIVE),
                )
            }
            val resume = allStreams.first { it.playlistId == playlistIds.first() && it.id % 2 == 0L }

            val programmes = mutableListOf<EpgProgram>()
            (favourites + resume).distinctBy { it.id }.forEach { stream ->
                programmes += EpgProgram(
                    playlistId = stream.playlistId,
                    xmltvChannelId = stream.epgKey!!,
                    title = "Now ${stream.name}",
                    startUtc = now - 10 * 60_000L,
                    endUtc = now + 20 * 60_000L,
                )
            }
            allStreams
                .filter { it.id % 10 == 0L && it !in favourites && it.id != resume.id }
                .take(BACKGROUND_CHANNELS)
                .forEach { stream ->
                    programmes += EpgProgram(
                        playlistId = stream.playlistId,
                        xmltvChannelId = stream.epgKey!!,
                        title = "Airing ${stream.id}",
                        startUtc = now - 5 * 60_000L,
                        endUtc = now + 25 * 60_000L,
                    )
                }
            val targetStart = now + 10 * 60_000L
            programmes += EpgProgram(
                playlistId = resume.playlistId,
                xmltvChannelId = resume.epgKey!!,
                title = TARGET_INIT,
                startUtc = targetStart,
                endUtc = targetStart + 30 * 60_000L,
            )
            stack.db.epgDao().insertPrograms(programmes)

            stack.settings.setResumeLastChannel(true)
            stack.settings.setLastChannel(resume.id)
            HomeFixture(
                playlistIds = playlistIds,
                favourites = favourites,
                resume = resume,
                targetStartUtc = targetStart,
                targetPlaylistId = resume.playlistId,
                targetEpgKey = resume.epgKey!!,
            )
        }
    }

    private fun unrelatedNowAiring(index: Int, playlistId: Long) = EpgProgram(
        playlistId = playlistId,
        xmltvChannelId = "tick-now-$index-${System.nanoTime()}",
        title = "Unrelated now $index",
        startUtc = System.currentTimeMillis() - 60_000L,
        endUtc = System.currentTimeMillis() + 60 * 60_000L,
    )

    private fun targetProgramme(fixture: HomeFixture, title: String) = EpgProgram(
        playlistId = fixture.targetPlaylistId,
        xmltvChannelId = fixture.targetEpgKey,
        title = title,
        startUtc = fixture.targetStartUtc,
        endUtc = fixture.targetStartUtc + 30 * 60_000L,
    )

    /** Polls the paused main looper and the published home until [title] shows. */
    private fun awaitUpcoming(title: String, timeoutMs: Long = 20_000L): Boolean {
        val looper = shadowOf(Looper.getMainLooper())
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            looper.idle()
            if (viewModel.home.value.upcoming.any { it.program.title == title }) return true
            Thread.sleep(1)
        }
        return false
    }

    private data class Sample(
        val latencyMs: Double,
        val insertMs: Double,
        val favouritePages: Int,
        val resumeLookups: Int,
        val upcomingQueries: Int,
    )

    private fun measureTick(fixture: HomeFixture, index: Int, prefix: String): Sample {
        val title = "$prefix-$index"
        stack.queryCounts.reset()
        val startNs = System.nanoTime()
        runBlocking {
            stack.db.epgDao().insertPrograms(
                listOf(
                    unrelatedNowAiring(index, fixture.playlistIds.first()),
                    targetProgramme(fixture, title),
                ),
            )
        }
        val insertedNs = System.nanoTime()
        check(awaitUpcoming(title)) { "home never showed $title" }
        val doneNs = System.nanoTime()
        return Sample(
            latencyMs = (doneNs - startNs) / 1_000_000.0,
            insertMs = (insertedNs - startNs) / 1_000_000.0,
            favouritePages = stack.queryCounts.favouritePages.get(),
            resumeLookups = stack.queryCounts.resumeLookups.get(),
            upcomingQueries = stack.queryCounts.upcomingQueries.get(),
        )
    }

    private fun setupLoadedHome(fixture: HomeFixture) {
        viewModel = viewModel()
        collectHome()
        assertTrue(
            "home did not load the seeded channels",
            awaitCondition(timeoutMs = 20_000) {
                val home = viewModel.home.value
                home.favourites.size == FAVOURITES_PER_PLAYLIST * PLAYLISTS &&
                    home.resume?.id == fixture.resume.id
            },
        )
        assertTrue("target programme missing from the seeded home", awaitUpcoming(TARGET_INIT))
    }

    @Test
    fun `epg only emission does not reload resume or favourite pages`() {
        val fixture = seedHome(streamsPerPlaylist = 60)
        try {
            setupLoadedHome(fixture)
            // One warm tick so a late initial invalidation cannot leak into the sample.
            measureTick(fixture, 0, "warm")
            val before = viewModel.home.value

            stack.queryCounts.reset()
            runBlocking {
                stack.db.epgDao().insertPrograms(
                    listOf(unrelatedNowAiring(99, fixture.playlistIds.first())),
                )
            }
            assertTrue(
                "the EPG tick never recomputed the upcoming programmes",
                awaitCondition(timeoutMs = 10_000) { stack.queryCounts.upcomingQueries.get() > 0 },
            )
            assertEquals(
                "favourite paging repeated on an EPG-only tick",
                0,
                stack.queryCounts.favouritePages.get(),
            )
            assertEquals(
                "resume lookup repeated on an EPG-only tick",
                0,
                stack.queryCounts.resumeLookups.get(),
            )
            assertEquals("home must not replay a different state", before, viewModel.home.value)
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `base reload after a favourite rename re-pages favourites and resume`() {
        val fixture = seedHome(streamsPerPlaylist = 60)
        try {
            setupLoadedHome(fixture)
            val nonResume = fixture.favourites.filter { it.id != fixture.resume.id }
            val renamed = nonResume.first()
            val removed = nonResume.last()
            val renamedTo = "Renamed ${renamed.id}"

            // Positive control for the SQL counters: a rename only invalidates
            // the streams table, which the pre-home production does not
            // observe, so the reload is forced by a favourite key change both
            // variants see. The toggled channel is never the resume target.
            stack.queryCounts.reset()
            runBlocking {
                stack.db.catalogDao().updateStreamPreferences(
                    id = renamed.id,
                    hidden = renamed.hidden,
                    customName = renamedTo,
                    manualNumber = renamed.manualNumber,
                    tag = renamed.tag,
                    epgOffsetMinutes = renamed.epgOffsetMinutes,
                    audioLanguage = renamed.audioLanguage,
                    subtitleLanguage = renamed.subtitleLanguage,
                    showOnTvHome = renamed.showOnTvHome,
                    forceSoftwareDecoder = renamed.forceSoftwareDecoder,
                    subtitleUri = renamed.subtitleUri,
                )
                stack.db.favouriteDao().delete(removed.playlistId, removed.uid, StreamKind.LIVE)
            }

            assertTrue(
                "home did not reload the renamed favourite after the base reload",
                awaitCondition(timeoutMs = 20_000) {
                    val home = viewModel.home.value
                    home.favourites.any { it.id == renamed.id && it.displayName == renamedTo } &&
                        home.favourites.none { it.id == removed.id }
                },
            )
            assertTrue(
                "favourite paging was not counted on a base reload",
                stack.queryCounts.favouritePages.get() > 0,
            )
            assertTrue(
                "resume lookup was not counted on a base reload",
                stack.queryCounts.resumeLookups.get() > 0,
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `epg only tick latency measured with warmup and samples`() {
        val fixture = seedHome(streamsPerPlaylist = STREAMS_PER_PLAYLIST)
        try {
            setupLoadedHome(fixture)
            repeat(WARMUPS) { measureTick(fixture, it, "warm") }
            val samples = (0 until SAMPLES).map { measureTick(fixture, it, "sample") }
            report(samples)
            assertTrue(
                "the measured tick did no EPG work",
                samples.all { it.upcomingQueries > 0 },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    private fun report(samples: List<Sample>) {
        val latency = samples.map { it.latencyMs }.sorted()
        val mean = latency.average()
        val variance = latency.sumOf { (it - mean) * (it - mean) } / (latency.size - 1)
        fun fmt(values: List<Double>) = values.joinToString(",") { String.format(Locale.ROOT, "%.2f", it) }
        println(
            "EPG092_BENCH playlists=$PLAYLISTS streamsPerPlaylist=$STREAMS_PER_PLAYLIST " +
                "favourites=${FAVOURITES_PER_PLAYLIST * PLAYLISTS} warmups=$WARMUPS samples=${samples.size} " +
                "latencyMs=[${fmt(samples.map { it.latencyMs })}] " +
                "insertMs=[${fmt(samples.map { it.insertMs })}] " +
                "medianMs=${String.format(Locale.ROOT, "%.2f", latency[latency.size / 2])} " +
                "meanMs=${String.format(Locale.ROOT, "%.2f", mean)} " +
                "varianceMs2=${String.format(Locale.ROOT, "%.2f", variance)} " +
                "minMs=${String.format(Locale.ROOT, "%.2f", latency.first())} " +
                "maxMs=${String.format(Locale.ROOT, "%.2f", latency.last())} " +
                "favouritePages=${samples.map { it.favouritePages }} " +
                "resumeLookups=${samples.map { it.resumeLookups }} " +
                "upcomingQueries=${samples.map { it.upcomingQueries }}",
        )
    }

    private companion object {
        const val PLAYLISTS = 3
        const val FAVOURITES_PER_PLAYLIST = 2
        const val BACKGROUND_CHANNELS = 150
        const val STREAMS_PER_PLAYLIST = 1_200
        const val WARMUPS = 2
        const val SAMPLES = 5
        const val TARGET_INIT = "target-init"
    }
}
