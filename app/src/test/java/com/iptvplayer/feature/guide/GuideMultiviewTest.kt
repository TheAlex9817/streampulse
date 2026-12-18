package com.iptvplayer.feature.guide

import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.repo.RecordingScheduleRepository
import com.iptvplayer.core.ui.navigation.decodeMultiviewStreamIds
import com.iptvplayer.core.ui.navigation.encodeMultiviewStreamIds
import com.iptvplayer.core.work.RecordingScheduler
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.awaitCondition
import android.os.Looper
import org.robolectric.Shadows.shadowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Multi-event selection in the guide is what feeds the automatic Multiview:
 * selected events keep their order, one channel never takes two panes, hidden
 * channels never enter the route, and the route ids round-trip.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GuideMultiviewTest {

    private fun stream(id: Long, hidden: Boolean = false) = Stream(
        id = id,
        playlistId = 1L,
        kind = StreamKind.LIVE,
        uid = "u$id",
        name = "Channel $id",
        streamUrl = "http://127.0.0.1:1/$id.ts",
        hidden = hidden,
    )

    private fun program(start: Long, title: String = "Match") = EpgProgram(
        playlistId = 1L,
        xmltvChannelId = "ch1",
        title = title,
        startUtc = start,
        endUtc = start + 3_600_000L,
    )

    @Test
    fun `selection keeps order and toggles the same event off`() {
        val first = stream(10)
        val second = stream(20)
        val match = program(1_000L)

        var selected = toggleGuideMultiviewSelection(emptyList(), first, match)
        selected = toggleGuideMultiviewSelection(selected, second, match)

        assertEquals(listOf(10L, 20L), guideMultiviewStreamIds(selected))

        selected = toggleGuideMultiviewSelection(selected, first, match)

        assertEquals(listOf(20L), guideMultiviewStreamIds(selected))
    }

    @Test
    fun `choosing another event on the same channel replaces it instead of duplicating a pane`() {
        val channel = stream(10)
        val firstMatch = program(1_000L, title = "First")
        val secondMatch = program(7_200_000L, title = "Second")

        var selected = toggleGuideMultiviewSelection(emptyList(), channel, firstMatch)
        selected = toggleGuideMultiviewSelection(selected, channel, secondMatch)

        assertEquals(1, selected.size)
        assertEquals(listOf(10L), guideMultiviewStreamIds(selected))
        assertEquals(secondMatch.startUtc, selected.single().program.startUtc)
    }

    @Test
    fun `route ids round-trip while dropping blanks and duplicates`() {
        val encoded = encodeMultiviewStreamIds(listOf(30L, 10L, 30L, -1L, 0L))

        assertEquals("30,10", encoded)
        assertEquals(listOf(30L, 10L), decodeMultiviewStreamIds(encoded))
        assertTrue(decodeMultiviewStreamIds(null).isEmpty())
        assertTrue(decodeMultiviewStreamIds(" ,nope, -4,0").isEmpty())
    }

    @Test
    fun `guide view model keeps live visible selections and rejects hidden channels`() = runBlocking {
        val stack = TestStack()
        try {
            val viewModel = GuideViewModel(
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
            val visible = stream(1)
            val hidden = stream(2, hidden = true)
            val match = program(3_600_000L)

            viewModel.toggleMultiviewSelection(visible, match)
            viewModel.toggleMultiviewSelection(hidden, match)

            assertEquals(listOf(1L), viewModel.multiviewStreamIds())
            assertTrue(viewModel.multiviewSelection.value.any {
                it.stream.id == visible.id && it.program.startUtc == match.startUtc
            })
            assertFalse(viewModel.multiviewSelection.value.any { it.stream.id == hidden.id })

            viewModel.clearMultiviewSelection()

            assertTrue(viewModel.multiviewStreamIds().isEmpty())
        } finally {
            stack.close()
        }
    }

    @Test
    fun `locked category channels stay out of the guide and cannot be selected`() = runBlocking {
        val stack = TestStack()
        try {
            stack.settings.setParentalPin("1234")
            val playlistId = stack.db.playlistDao().insert(
                Playlist(name = "p", type = PlaylistType.M3U, url = "http://host/list.m3u"),
            )
            val lockedCategory = stack.db.catalogDao().insertCategory(
                Category(
                    playlistId = playlistId,
                    name = "Locked",
                    kind = StreamKind.LIVE,
                    locked = true,
                ),
            )
            stack.db.catalogDao().insertStreams(
                listOf(
                    Stream(
                        playlistId = playlistId,
                        categoryId = lockedCategory,
                        kind = StreamKind.LIVE,
                        uid = "locked",
                        name = "Locked",
                        streamUrl = "http://127.0.0.1:1/locked.ts",
                        epgKey = "ch-locked",
                    ),
                    Stream(
                        playlistId = playlistId,
                        kind = StreamKind.LIVE,
                        uid = "open",
                        name = "Open",
                        streamUrl = "http://127.0.0.1:1/open.ts",
                        epgKey = "ch-open",
                        sortIndex = 1,
                    ),
                ),
            )
            val channels = stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE)
            val locked = channels.first { it.categoryId == lockedCategory }
            val open = channels.first { it.categoryId == null }
            val now = System.currentTimeMillis()
            stack.db.epgDao().insertPrograms(
                channels.map {
                    EpgProgram(
                        playlistId = playlistId,
                        xmltvChannelId = it.epgKey!!,
                        title = "Show ${it.id}",
                        startUtc = now - 600_000L,
                        endUtc = now + 3_000_000L,
                    )
                },
            )
            val viewModel = GuideViewModel(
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

            assertTrue("guide did not load", awaitCondition { !viewModel.state.value.loading })
            assertTrue(
                "visible channel missing from the guide",
                viewModel.state.value.rows.any { it.stream.id == open.id },
            )
            assertFalse(
                "locked category leaked into the guide",
                viewModel.state.value.rows.any { it.stream.id == locked.id },
            )

            val match = program(now)
            viewModel.toggleMultiviewSelection(locked, match)
            viewModel.toggleMultiviewSelection(open, match)

            assertEquals(listOf(open.id), viewModel.multiviewStreamIds())
        } finally {
            stack.close()
        }
    }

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

    /** A locked-category channel with EPG, plus the playlist it lives in. */
    private suspend fun lockedChannel(stack: TestStack): Pair<Stream, EpgProgram> {
        val playlistId = stack.db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.M3U, url = "http://host/list.m3u"),
        )
        val lockedCategory = stack.db.catalogDao().insertCategory(
            Category(
                playlistId = playlistId,
                name = "Locked",
                kind = StreamKind.LIVE,
                locked = true,
            ),
        )
        stack.db.catalogDao().insertStreams(
            listOf(
                Stream(
                    playlistId = playlistId,
                    categoryId = lockedCategory,
                    kind = StreamKind.LIVE,
                    uid = "locked",
                    name = "Locked",
                    streamUrl = "http://127.0.0.1:1/locked.ts",
                    epgKey = "ch-locked",
                ),
            ),
        )
        val channel = stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE).single()
        val now = System.currentTimeMillis()
        val program = EpgProgram(
            playlistId = playlistId,
            xmltvChannelId = "ch-locked",
            title = "Match",
            startUtc = now - 600_000L,
            endUtc = now + 3_000_000L,
        )
        stack.db.epgDao().insertPrograms(listOf(program))
        return channel to program
    }

    @Test
    fun `relock without filter change drops restricted rows and rejects the selection`() =
        runBlocking {
            val stack = TestStack()
            try {
                val (channel, program) = lockedChannel(stack)
                val viewModel = guideViewModel(stack)
                // No PIN yet: the locked group is visible, like live TV.
                assertTrue(
                    "restricted channel missing before the relock",
                    awaitCondition { viewModel.state.value.rows.any { it.stream.id == channel.id } },
                )

                // A PIN appears while the same filters stay selected.
                stack.settings.setParentalPin("1234")

                assertTrue(
                    "relock did not drop the restricted row",
                    awaitCondition {
                        viewModel.state.value.rows.none { it.stream.id == channel.id }
                    },
                )
                viewModel.toggleMultiviewSelection(channel, program)
                assertTrue(
                    "a relocked channel was selected",
                    viewModel.multiviewStreamIds().isEmpty(),
                )
            } finally {
                stack.close()
            }
        }

    @Test
    fun `unlocking categories shows restricted rows without changing filters`() = runBlocking {
        val stack = TestStack()
        try {
            stack.settings.setParentalPin("1234")
            val (channel, program) = lockedChannel(stack)
            val viewModel = guideViewModel(stack)
            assertTrue("guide did not load", awaitCondition { !viewModel.state.value.loading })
            assertTrue(
                "locked row leaked before unlocking",
                viewModel.state.value.rows.none { it.stream.id == channel.id },
            )

            stack.parentalGate.revealCategories()

            assertTrue(
                "unlock did not reveal the restricted row",
                awaitCondition { viewModel.state.value.rows.any { it.stream.id == channel.id } },
            )

            // Ordinary selection still works once the new policy is published.
            viewModel.toggleMultiviewSelection(channel, program)
            assertEquals(listOf(channel.id), viewModel.multiviewStreamIds())
        } finally {
            stack.close()
        }
    }

    @Test
    fun `relock fails closed while the new policy is still loading`() = runBlocking {
        val stack = TestStack()
        try {
            val (channel, program) = lockedChannel(stack)
            val viewModel = guideViewModel(stack)
            assertTrue(
                "restricted channel missing before the relock",
                awaitCondition { viewModel.state.value.rows.any { it.stream.id == channel.id } },
            )
            viewModel.toggleMultiviewSelection(channel, program)
            assertEquals(listOf(channel.id), viewModel.multiviewStreamIds())
            val epoch = viewModel.permissionEpoch.value

            // A PIN appears while the same filters stay selected.
            stack.settings.setParentalPin("1234")

            // Step the main looper one task at a time: the reload must fail
            // closed before it suspends on the category lookup, so the loop
            // stops right after invalidation, with the load still running.
            val looper = shadowOf(Looper.getMainLooper())
            var guard = 0
            while (viewModel.state.value.rows.isNotEmpty() && guard++ < 500) {
                try {
                    looper.runOneTask()
                } catch (_: IllegalStateException) {
                    Thread.sleep(10)
                }
            }

            assertTrue("reload never invalidated the rows", viewModel.state.value.rows.isEmpty())
            assertTrue("reload should still be running", viewModel.state.value.loading)
            assertTrue("inspector epoch did not change", viewModel.permissionEpoch.value > epoch)
            assertTrue(
                "stale selection was not removed immediately",
                viewModel.multiviewSelection.value.isEmpty(),
            )

            // The category lookup is still suspended: an old toggle is refused.
            viewModel.toggleMultiviewSelection(channel, program)
            assertTrue(
                "stale toggle was accepted during the reload",
                viewModel.multiviewStreamIds().isEmpty(),
            )

            // The refresh finishes: the restricted row stays gone and locked.
            looper.idle()
            assertTrue(awaitCondition { !viewModel.state.value.loading })
            assertTrue(viewModel.state.value.rows.none { it.stream.id == channel.id })
            viewModel.toggleMultiviewSelection(channel, program)
            assertTrue(viewModel.multiviewStreamIds().isEmpty())
        } finally {
            stack.close()
        }
    }
}
