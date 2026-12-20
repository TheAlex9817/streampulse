package com.iptvplayer.core.playback

import android.os.Looper
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.PlaybackEngine
import com.iptvplayer.core.player.SourceEvent
import com.iptvplayer.core.player.SourceHistory
import com.iptvplayer.core.player.SourceObservation
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.awaitCondition
import java.io.File
import java.util.concurrent.Executor
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * One app-scoped session owns the single active player, its handle owner and
 * its zapping state, and keeps them alive across presenter/navigation churn.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackSessionControllerTest {

    private lateinit var stack: TestStack
    private lateinit var channels: List<Stream>

    @Before
    fun setUp() = runBlocking {
        stack = TestStack()
        stack.settings.setTimeshiftEnabled(false)
        val playlistId = stack.db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.M3U, url = "http://host/list.m3u"),
        )
        stack.db.catalogDao().insertStreams(
            (1..3).map { index ->
                Stream(
                    playlistId = playlistId,
                    kind = StreamKind.LIVE,
                    uid = "live:$index",
                    name = "Channel $index",
                    streamUrl = "http://127.0.0.1:1/$index.ts",
                    sortIndex = index,
                )
            },
        )
        channels = stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE)
        clearHandle()
    }

    @After
    fun tearDown() {
        clearHandle()
        stack.close()
    }

    private fun clearHandle() {
        val cleanup = PlaybackHandle.install(
            PlaybackHandle.Actions(play = {}, pause = {}, next = {}, previous = {}),
        ) { 0L }
        cleanup.release()
    }

    private fun startFirst() {
        stack.playbackSession.startStream(channels[0].id)
        assertTrue(awaitCondition { stack.playbackSession.stream.value?.id == channels[0].id })
        assertTrue(awaitCondition { stack.playbackSession.player.value != null })
        assertTrue(awaitCondition { stack.playbackSession.channelList.value.size == 3 })
    }

    @Test
    fun `one session owns the player handle and now playing projection`() {
        startFirst()
        val session = stack.playbackSession
        assertNotNull(PlaybackHandle.actions)
        assertEquals("Channel 1", session.nowPlaying.value?.title)
        assertEquals(StreamKind.LIVE, session.nowPlaying.value?.kind)
        assertEquals(channels[0].id, PlaybackHandle.nowPlaying.value?.streamId)
    }

    @Test
    fun `zapping reuses the single player and updates the session identity`() {
        startFirst()
        val session = stack.playbackSession
        val player = session.player.value
        val handle = PlaybackHandle.actions

        session.next()
        assertTrue(awaitCondition { session.stream.value?.id == channels[1].id })
        assertSame("zapping must reuse the session player", player, session.player.value)
        assertSame("zapping must keep the session owner", handle, PlaybackHandle.actions)
        assertEquals("Channel 2", session.nowPlaying.value?.title)

        session.previous()
        assertTrue(awaitCondition { session.stream.value?.id == channels[0].id })
        assertSame(player, session.player.value)
        assertEquals("Channel 1", session.nowPlaying.value?.title)
    }

    @Test
    fun `two next presses while a switch is pending advance twice instead of replaying the target`() {
        startFirst()
        val session = stack.playbackSession
        val existing = runBlocking { stack.playerFactory.create(enableCast = false, timeshift = false) }
        // Hold the switch lock inside adoption: both presses then compute their
        // target before either switch can publish a new channel.
        stack.queryExecutor.close()
        session.adopt(channels[1], existing)
        assertTrue(
            awaitCondition {
                session.player.value === existing && session.stream.value?.id == channels[1].id
            },
        )

        session.next()
        session.next()
        stack.queryExecutor.open()

        assertTrue(
            "two presses from channel 2 must reach channel 1, not replay channel 3",
            awaitCondition { session.stream.value?.id == channels[0].id },
        )
    }

    @Test
    fun `adoption reserves its place at call time and does not drop a newer next press`() {
        startFirst()
        val session = stack.playbackSession
        val existing = runBlocking { stack.playerFactory.create(enableCast = false, timeshift = false) }
        stack.queryExecutor.close()
        try {
            // This zap takes the switch lock and parks in a gated query.
            session.zapTo(channels[1])
            // Adoption waits for that lock; the next press is newer than both.
            session.adopt(channels[0], existing)
            session.next()
        } finally {
            stack.queryExecutor.open()
        }
        assertTrue(
            "the next press after adoption must land on channel 2",
            awaitCondition {
                session.player.value === existing && session.stream.value?.id == channels[1].id
            },
        )
    }

    @Test
    fun `external handoff does not leave a stale pending target`() {
        startFirst()
        val session = stack.playbackSession
        val app = Shadows.shadowOf(RuntimeEnvironment.getApplication())
        runBlocking { stack.settings.setPlaybackEngine(PlaybackEngine.External) }

        session.zapTo(channels[2])
        assertTrue(
            "the external handoff never opened a player",
            awaitCondition { app.nextStartedActivity != null },
        )
        runBlocking { stack.settings.setPlaybackEngine(PlaybackEngine.Media3) }

        session.next()
        assertTrue(
            "next must advance from the playing channel, not the handed-off one",
            awaitCondition { session.stream.value?.id == channels[1].id },
        )
    }

    @Test
    fun `re-selecting the playing channel retires a pending tune without restarting it`() {
        startFirst()
        val session = stack.playbackSession
        val media = session.player.value!!.activePlayer.currentMediaItem
        stack.queryExecutor.close()
        try {
            session.startStream(channels[1].id)
            session.zapTo(channels[0])
        } finally {
            stack.queryExecutor.open()
        }
        assertFalse(
            "the retired tune must not start playback",
            awaitCondition(timeoutMs = 2_000) { session.stream.value?.id != channels[0].id },
        )
        assertEquals(channels[0].id, session.stream.value?.id)
        assertSame(
            "re-selecting the playing channel must not restart it",
            media,
            session.player.value!!.activePlayer.currentMediaItem,
        )
    }

    @Test
    fun `adopting a multiview player hands it over without creating a second owner`() {
        val session = stack.playbackSession
        val existing = runBlocking { stack.playerFactory.create(enableCast = false, timeshift = false) }
        session.adopt(channels[1], existing)

        assertTrue(awaitCondition { session.stream.value?.id == channels[1].id })
        assertTrue(awaitCondition { session.player.value === existing })
        assertEquals("Channel 2", session.nowPlaying.value?.title)
        assertNotNull(PlaybackHandle.actions)

        // Zapping after the handoff continues with the adopted player.
        session.zapTo(channels[2])
        assertTrue(awaitCondition { session.stream.value?.id == channels[2].id })
        assertSame(existing, session.player.value)
    }

    @Test
    fun `stress 1000 channel changes keep one player and publish each target`() {
        startFirst()
        val session = stack.playbackSession
        val player = session.player.value
        val handle = PlaybackHandle.actions
        for (step in 1..1000) {
            val expected = channels[step % channels.size].id
            session.next()
            assertTrue("Wrong channel at step $step", awaitCondition {
                session.stream.value?.id == expected && PlaybackHandle.nowPlaying.value?.streamId == expected
            })
            assertSame(player, session.player.value)
            assertSame(handle, PlaybackHandle.actions)
        }
    }

    @Test
    fun `stop releases the player and clears the session`() {
        startFirst()
        val session = stack.playbackSession
        session.stop()

        assertTrue(awaitCondition { session.player.value == null })
        assertNull(session.stream.value)
        assertNull(session.nowPlaying.value)
        assertNull(PlaybackHandle.actions)
        assertTrue(awaitCondition { !session.isActive })
    }

    @Test
    fun `stop during a pending tune leaves the session stopped`() {
        val session = stack.playbackSession
        // The tune is stuck in its channel lookup, before it takes the switch lock.
        stack.queryExecutor.close()
        session.startStream(channels[1].id)
        session.stop()
        stack.queryExecutor.open()

        assertFalse(
            "a tune pending when stop ran must not start playback afterwards",
            awaitCondition(timeoutMs = 2_000) { session.stream.value != null },
        )
        assertNull(session.stream.value)
        assertNull(session.player.value)
    }

    @Test
    fun `closing the stack waits for a stop queued behind an in-flight adoption`() {
        val session = stack.playbackSession
        val existing = runBlocking { stack.playerFactory.create(enableCast = false, timeshift = false) }
        // Hold the session switch lock: the adoption suspends on a gated Room
        // call after it has published the adopted player.
        stack.queryExecutor.close()
        session.adopt(channels[1], existing)
        assertTrue(
            "adoption must publish the player while still holding the switch lock",
            awaitCondition { session.player.value === existing },
        )
        session.stop()
        // A single idle cannot finish that stop: the adoption still owns the lock.
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertSame(existing, session.player.value)

        // Let the gated query finish only after that idle would have run.
        val opener = thread(name = "test-stack-gate-opener") {
            Thread.sleep(500)
            stack.queryExecutor.open()
        }
        stack.close()
        opener.join()

        val released = session.player.value == null
        if (!released) {
            // A broken teardown must not poison the following tests: finish the
            // leaked work here instead of leaving it to the next sandbox.
            if (!awaitCondition(timeoutMs = 2_000) { session.player.value == null }) {
                session.cancelScopeForTest()
                awaitCondition(timeoutMs = 2_000) { session.player.value == null }
            }
        }
        assertTrue("close must wait for the queued stop before disposing dependencies", released)
        assertTrue(
            "teardown left queued work on the main looper",
            Shadows.shadowOf(Looper.getMainLooper()).isIdle,
        )
    }

    @Test
    fun `channel list refreshes from the catalog and keeps order and manual numbers`() {
        startFirst()
        val session = stack.playbackSession
        val playlistId = channels[0].playlistId
        runBlocking {
            stack.db.catalogDao().updateStreams(
                listOf(channels[1].copy(name = "Channel 2 refreshed", manualNumber = 42)),
            )
            stack.db.catalogDao().insertStreams(
                listOf(
                    Stream(
                        playlistId = playlistId,
                        kind = StreamKind.LIVE,
                        uid = "live:4",
                        name = "Channel 4",
                        streamUrl = "http://127.0.0.1:1/4.ts",
                        sortIndex = 4,
                    ),
                ),
            )
        }

        assertTrue(awaitCondition { session.channelList.value.size == 4 })
        val refreshed = session.channelList.value
        assertEquals(
            listOf(channels[0].id, channels[1].id, channels[2].id),
            refreshed.take(3).map { it.id },
        )
        assertEquals("Channel 2 refreshed", refreshed[1].name)
        assertEquals(42, refreshed[1].manualNumber)
        assertEquals("Channel 4", refreshed.last().name)
        assertEquals(channels[1].id, runBlocking { session.findByNumber(42) }?.id)

        session.next()
        assertTrue(awaitCondition { session.stream.value?.id == channels[1].id })
    }

    @Test
    fun `numeric target outside the selected category keeps next and previous working`() {
        val playlistId = channels[0].playlistId
        val categoryA = runBlocking {
            stack.db.catalogDao().insertCategory(
                Category(playlistId = playlistId, name = "A", kind = StreamKind.LIVE),
            )
        }
        val categoryB = runBlocking {
            stack.db.catalogDao().insertCategory(
                Category(playlistId = playlistId, name = "B", kind = StreamKind.LIVE),
            )
        }
        runBlocking {
            stack.db.catalogDao().updateStreams(
                listOf(
                    channels[0].copy(categoryId = categoryA),
                    channels[1].copy(categoryId = categoryA),
                    channels[2].copy(categoryId = categoryB, manualNumber = 7),
                ),
            )
        }
        val session = stack.playbackSession
        session.startStream(channels[0].id, categoryId = categoryA)
        assertTrue(
            awaitCondition {
                session.stream.value?.id == channels[0].id &&
                    session.channelList.value.map { it.id } ==
                    listOf(channels[0].id, channels[1].id)
            },
        )

        val target = runBlocking { session.findByNumber(7) }
        assertEquals(channels[2].id, target?.id)
        session.zapTo(target!!)
        assertTrue(awaitCondition { session.stream.value?.id == channels[2].id })
        assertTrue(
            awaitCondition {
                session.channelList.value.map { it.id } == channels.map { it.id }
            },
        )

        session.next()
        assertTrue(awaitCondition { session.stream.value?.id == channels[0].id })
        session.previous()
        assertTrue(awaitCondition { session.stream.value?.id == channels[2].id })
    }

    @Test
    fun `a stale channel list publication cannot clear the category of a newer tune`() {
        val playlistId = channels[0].playlistId
        val categoryA = runBlocking {
            stack.db.catalogDao().insertCategory(
                Category(playlistId = playlistId, name = "A", kind = StreamKind.LIVE),
            )
        }
        val categoryB = runBlocking {
            stack.db.catalogDao().insertCategory(
                Category(playlistId = playlistId, name = "B", kind = StreamKind.LIVE),
            )
        }
        runBlocking {
            stack.db.catalogDao().updateStreams(
                listOf(
                    channels[0].copy(categoryId = categoryA),
                    channels[1].copy(categoryId = categoryA),
                    channels[2].copy(categoryId = categoryB),
                ),
            )
        }
        // Per-profile source history gives an independent signal that the
        // constraints observer processed a change: play counts 1, 2 and 3.
        val directory = File(stack.context.filesDir, "source_stability")
        val direct = Executor { it.run() }
        runBlocking {
            for (profile in 1L..3L) {
                val history = SourceHistory.open(
                    File(directory, "profile_${profile}_playlist_$playlistId.json"),
                    executor = direct,
                )
                repeat(profile.toInt()) { sample ->
                    history.record(
                        channels[0].id,
                        SourceObservation(channels[0].streamUrl, SourceEvent.PLAYED),
                        nowMs = profile * 10 + sample,
                    )
                }
            }
        }

        val session = stack.playbackSession
        session.startStream(channels[0].id, categoryId = categoryA)
        assertTrue(
            awaitCondition {
                session.stream.value?.id == channels[0].id &&
                    session.channelList.value.map { it.id } ==
                    listOf(channels[0].id, channels[1].id)
            },
        )
        // Prime the constraints observer while its database is still available.
        runBlocking { stack.settings.setActiveProfile(1L) }
        assertTrue(
            "priming publication not observed",
            awaitCondition { session.sourceHistory.value.any { it.stats?.plays == 1 } },
        )

        val existing = runBlocking {
            stack.playerFactory.create(enableCast = false, timeshift = false)
        }
        stack.queryExecutor.close()
        try {
            // Adoption holds the switch lock on a gated query: the newer tune
            // can look up its channel but never switch while the observer
            // publishes for the channel still on screen.
            session.adopt(channels[0], existing)
            assertTrue(awaitCondition { session.player.value === existing })
            session.startStream(channels[2].id, categoryId = categoryB)

            runBlocking { stack.settings.setActiveProfile(2L) }
            assertTrue(
                "second publication not observed",
                awaitCondition { session.sourceHistory.value.any { it.stats?.plays == 2 } },
            )
            // The third change proves the second publication finished: the
            // only publication left in flight is then harmless in both states.
            runBlocking { stack.settings.setActiveProfile(3L) }
            assertTrue(
                "third publication not observed",
                awaitCondition { session.sourceHistory.value.any { it.stats?.plays == 3 } },
            )
        } finally {
            stack.queryExecutor.open()
        }

        val tuned = awaitCondition {
            session.stream.value?.id == channels[2].id &&
                session.channelList.value.map { it.id } == listOf(channels[2].id)
        }
        assertTrue(
            "the newer tune's category was lost: ${session.channelList.value.map { it.id }}",
            tuned,
        )
    }

    @Test
    fun `category lock refresh still applies while a newer tune is pending`() {
        val playlistId = channels[0].playlistId
        val lockedCategory = runBlocking {
            stack.db.catalogDao().insertCategory(
                Category(
                    playlistId = playlistId,
                    name = "Locked",
                    kind = StreamKind.LIVE,
                    locked = true,
                ),
            )
        }
        runBlocking {
            stack.db.catalogDao().updateStreams(
                listOf(channels[0].copy(categoryId = lockedCategory)),
            )
        }
        // Per-profile source history: play counts 1, 2 and 3 are independent
        // signals that the constraints observer processed a change, without
        // reading the channel list.
        val directory = File(stack.context.filesDir, "source_stability")
        val direct = Executor { it.run() }
        runBlocking {
            for (profile in 1L..3L) {
                val history = SourceHistory.open(
                    File(directory, "profile_${profile}_playlist_$playlistId.json"),
                    executor = direct,
                )
                repeat(profile.toInt()) { sample ->
                    history.record(
                        channels[1].id,
                        SourceObservation(channels[1].streamUrl, SourceEvent.PLAYED),
                        nowMs = profile * 10 + sample,
                    )
                }
            }
        }

        val session = stack.playbackSession
        // No PIN yet: the later-locked channel plays and becomes a recent.
        session.startStream(channels[0].id)
        assertTrue(
            awaitCondition {
                session.stream.value?.id == channels[0].id && session.channelList.value.size == 3
            },
        )
        session.startStream(channels[1].id)
        assertTrue(awaitCondition { session.stream.value?.id == channels[1].id })
        assertTrue(
            awaitCondition { session.recentChannels.value.map { it.id } == listOf(channels[0].id) },
        )
        // Prime the constraints observer while its database is still available.
        runBlocking { stack.settings.setActiveProfile(1L) }
        assertTrue(
            "priming publication not observed",
            awaitCondition { session.sourceHistory.value.any { it.stats?.plays == 1 } },
        )

        stack.queryExecutor.close()
        try {
            // This tune never resolves, so it stays pending in its lookup.
            session.startStream(Long.MAX_VALUE / 2)
            // The parent locks the app: channel 0 is no longer permitted and the
            // observer republishes for channel 1 while the tune is pending.
            runBlocking { stack.settings.setParentalPin("1234") }
            runBlocking { stack.settings.setActiveProfile(2L) }
            assertTrue(
                "second publication not observed",
                awaitCondition { session.sourceHistory.value.any { it.stats?.plays == 2 } },
            )
            // A third change proves the second publication finished.
            runBlocking { stack.settings.setActiveProfile(3L) }
            assertTrue(
                "third publication not observed",
                awaitCondition { session.sourceHistory.value.any { it.stats?.plays == 3 } },
            )

            assertTrue(
                "locked channel stayed in the zapping list: " +
                    session.channelList.value.map { it.id },
                session.channelList.value.none { it.id == channels[0].id },
            )
            assertTrue(
                "locked channel stayed in recents: ${session.recentChannels.value.map { it.id }}",
                session.recentChannels.value.none { it.id == channels[0].id },
            )
        } finally {
            stack.queryExecutor.open()
        }

        assertTrue(awaitCondition { session.transport.value.hasError })
        session.next()
        assertTrue(awaitCondition { session.stream.value?.id == channels[2].id })
        session.next()
        assertTrue(
            "next reached the locked channel",
            awaitCondition { session.stream.value?.id == channels[1].id },
        )
    }

    @Test
    fun `failed tune to another category keeps next working after a profile refresh`() {
        val playlistId = channels[0].playlistId
        val categoryA = runBlocking {
            stack.db.catalogDao().insertCategory(
                Category(playlistId = playlistId, name = "A", kind = StreamKind.LIVE),
            )
        }
        val categoryB = runBlocking {
            stack.db.catalogDao().insertCategory(
                Category(playlistId = playlistId, name = "B", kind = StreamKind.LIVE),
            )
        }
        runBlocking {
            stack.db.catalogDao().updateStreams(
                listOf(
                    channels[0].copy(categoryId = categoryA),
                    channels[1].copy(categoryId = categoryA),
                    channels[2].copy(categoryId = categoryB),
                ),
            )
        }
        // Per-profile source history: play counts 1, 2 and 3 are independent
        // signals that the constraints observer processed a change, without
        // reading the channel list.
        val directory = File(stack.context.filesDir, "source_stability")
        val direct = Executor { it.run() }
        runBlocking {
            for (profile in 1L..3L) {
                val history = SourceHistory.open(
                    File(directory, "profile_${profile}_playlist_$playlistId.json"),
                    executor = direct,
                )
                repeat(profile.toInt()) { sample ->
                    history.record(
                        channels[0].id,
                        SourceObservation(channels[0].streamUrl, SourceEvent.PLAYED),
                        nowMs = profile * 10 + sample,
                    )
                }
            }
        }

        val session = stack.playbackSession
        session.startStream(channels[0].id, categoryId = categoryA)
        assertTrue(
            awaitCondition {
                session.stream.value?.id == channels[0].id &&
                    session.channelList.value.map { it.id } ==
                    listOf(channels[0].id, channels[1].id)
            },
        )
        // Prime the constraints observer while its database is still available.
        runBlocking { stack.settings.setActiveProfile(1L) }
        assertTrue(
            "priming publication not observed",
            awaitCondition { session.sourceHistory.value.any { it.stats?.plays == 1 } },
        )

        stack.queryExecutor.close()
        try {
            // A tune to a channel that does not exist, chosen from category B.
            // Its lookup is held, so the session is still on the category A
            // channel when the profile refresh republishes the list.
            session.startStream(Long.MAX_VALUE / 2, categoryId = categoryB)
            runBlocking { stack.settings.setActiveProfile(2L) }
            assertTrue(
                "second publication not observed",
                awaitCondition { session.sourceHistory.value.any { it.stats?.plays == 2 } },
            )
            // The third change proves the second publication finished.
            runBlocking { stack.settings.setActiveProfile(3L) }
            assertTrue(
                "third publication not observed",
                awaitCondition { session.sourceHistory.value.any { it.stats?.plays == 3 } },
            )
        } finally {
            stack.queryExecutor.open()
        }

        // The held lookup resolves to nothing: the tune fails and the playing
        // channel stays on screen.
        assertTrue(
            "the missing channel tune did not fail",
            awaitCondition { session.transport.value.hasError },
        )
        val idsAfterFailure = session.channelList.value.map { it.id }
        session.next()
        val advanced = awaitCondition { session.stream.value?.id == channels[1].id }
        assertEquals(
            "after the failed tune: list=$idsAfterFailure next=${session.stream.value?.id}",
            channels[1].id,
            session.stream.value?.id,
        )
        assertTrue("next did not advance: list=$idsAfterFailure", advanced)
        assertEquals(
            "channel list after the failed tune",
            listOf(channels[0].id, channels[1].id),
            idsAfterFailure,
        )
    }

    @Test
    fun `same channel catch-up windows and live are distinct targets`() {
        val session = stack.playbackSession
        val start = 1_700_000_000_000L
        val end = start + 1_800_000L
        session.startStream(channels[0].id)
        assertTrue(
            awaitCondition {
                session.stream.value?.streamUrl == channels[0].streamUrl &&
                    session.player.value != null
            },
        )
        val player = session.player.value

        session.startStream(channels[0].id, catchupStartUtc = start, catchupEndUtc = end)
        assertTrue(
            awaitCondition {
                session.stream.value?.streamUrl?.contains("utc=${start / 1000}") == true
            },
        )
        val firstWindow = session.stream.value!!.streamUrl
        assertSame(player, session.player.value)

        val later = start + 3_600_000L
        session.startStream(
            channels[0].id,
            catchupStartUtc = later,
            catchupEndUtc = end + 3_600_000L,
        )
        assertTrue(awaitCondition { session.stream.value?.streamUrl != firstWindow })
        assertTrue(
            awaitCondition {
                session.stream.value?.streamUrl?.contains("utc=${later / 1000}") == true
            },
        )
        assertSame(player, session.player.value)

        session.startStream(channels[0].id)
        assertTrue(awaitCondition { session.stream.value?.streamUrl == channels[0].streamUrl })
        assertSame(player, session.player.value)
    }

    @Test
    fun `adopted player is not restarted for the same live channel`() {
        val session = stack.playbackSession
        val existing = runBlocking { stack.playerFactory.create(enableCast = false, timeshift = false) }
        existing.play(channels[1])
        val media = existing.activePlayer.currentMediaItem
        session.adopt(channels[1], existing)
        assertTrue(awaitCondition { session.stream.value?.id == channels[1].id })
        assertSame(existing, session.player.value)
        assertNotNull(media)

        session.startStream(channels[1].id)
        repeat(10) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertSame(existing, session.player.value)
        assertSame(media, existing.activePlayer.currentMediaItem)
    }

    private fun startRadio(radio: Stream): PlaybackSessionController {
        val session = stack.playbackSession
        session.startStream(radio.id)
        assertTrue(
            awaitCondition {
                session.stream.value?.id == radio.id && session.player.value != null
            },
        )
        return session
    }

    private fun radioChannel(): Stream {
        val playlistId = channels[0].playlistId
        runBlocking {
            stack.db.catalogDao().insertStreams(
                listOf(
                    Stream(
                        playlistId = playlistId,
                        kind = StreamKind.LIVE,
                        uid = "live:radio",
                        name = "Radio One",
                        streamUrl = "http://127.0.0.1:1/radio",
                        sortIndex = 4,
                    ),
                ),
            )
        }
        return runBlocking { stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE) }
            .first { it.uid == "live:radio" }
    }

    @Test
    fun `radio to video with background audio disabled stops the service`() {
        val app = Shadows.shadowOf(RuntimeEnvironment.getApplication())
        val radio = radioChannel()
        val session = startRadio(radio)
        assertTrue(
            awaitCondition {
                app.nextStartedService?.component?.className == PlaybackService::class.java.name
            },
        )
        assertTrue(awaitCondition { session.player.value!!.activePlayer.playWhenReady })

        session.startStream(channels[0].id)
        assertTrue(awaitCondition { session.stream.value?.id == channels[0].id })
        assertTrue(
            awaitCondition {
                app.nextStoppedService?.component?.className == PlaybackService::class.java.name
            },
        )
        assertTrue(awaitCondition { session.player.value!!.activePlayer.playWhenReady })
    }

    @Test
    fun `video replacing backgrounded radio pauses and resumes when visible again`() {
        val app = Shadows.shadowOf(RuntimeEnvironment.getApplication())
        val radio = radioChannel()
        val session = startRadio(radio)
        assertTrue(
            awaitCondition {
                app.nextStartedService?.component?.className == PlaybackService::class.java.name
            },
        )
        assertTrue(awaitCondition { session.player.value!!.activePlayer.playWhenReady })

        session.onBackground()
        assertTrue(session.player.value!!.activePlayer.playWhenReady)

        session.startStream(channels[0].id)
        assertTrue(awaitCondition { session.stream.value?.id == channels[0].id })
        assertTrue(
            awaitCondition {
                app.nextStoppedService?.component?.className == PlaybackService::class.java.name
            },
        )
        assertTrue(
            awaitCondition { !session.player.value!!.activePlayer.playWhenReady },
        )

        session.onForeground()
        assertTrue(awaitCondition { session.player.value!!.activePlayer.playWhenReady })
    }

    @Test
    fun `radio keeps playing in the background while its service is running`() {
        val radio = radioChannel()
        val session = startRadio(radio)
        assertTrue(awaitCondition { session.player.value!!.activePlayer.playWhenReady })
        session.onBackground()
        assertTrue(session.player.value!!.activePlayer.playWhenReady)
        session.onForeground()
        assertTrue(session.player.value!!.activePlayer.playWhenReady)
    }

    @Test
    fun `video with background audio enabled keeps the service and background playback`() {
        runBlocking { stack.settings.setBackgroundAudio(true) }
        val app = Shadows.shadowOf(RuntimeEnvironment.getApplication())
        val radio = radioChannel()
        val session = startRadio(radio)
        assertTrue(
            awaitCondition {
                app.nextStartedService?.component?.className == PlaybackService::class.java.name
            },
        )
        session.startStream(channels[0].id)
        assertTrue(awaitCondition { session.stream.value?.id == channels[0].id })
        assertTrue(
            awaitCondition {
                app.nextStartedService?.component?.className == PlaybackService::class.java.name
            },
        )
        assertNull(app.nextStoppedService)
        session.onBackground()
        assertTrue(session.player.value!!.activePlayer.playWhenReady)
    }

    @Test
    fun `known stable alternative is selected automatically and exposed in live info`() = runBlocking {
        val channel = channels[0]
        val alternative = "http://127.0.0.1:1/alt.ts"
        assertTrue(stack.streamSources.add(channel.id, alternative, channel.streamUrl))
        val file = File(
            File(stack.context.filesDir, "source_stability"),
            "profile_0_playlist_${channel.playlistId}.json",
        )
        val direct = Executor { it.run() }
        SourceHistory.open(file, executor = direct).record(
            channel.id,
            SourceObservation(
                url = alternative,
                event = SourceEvent.PLAYED,
                width = 1920,
                height = 1080,
                bitrateBps = 5_000_000,
            ),
            nowMs = 1L,
        )

        val session = stack.playbackSession
        session.startStream(channel.id)
        assertTrue(awaitCondition { session.stream.value?.id == channel.id && session.player.value != null })
        assertTrue(
            awaitCondition {
                session.player.value?.activePlayer?.currentMediaItem
                    ?.localConfiguration?.uri?.toString() == alternative
            },
        )
        assertTrue(
            awaitCondition {
                session.sourceHistory.value.any { it.index == 1 && it.stats?.plays == 1 }
            },
        )
        assertEquals(2, session.sourceHistory.value.size)
    }

    @Test
    fun `source history never crosses profiles or playlists`() = runBlocking {
        val channel = channels[0]
        val alternative = "http://127.0.0.1:1/alt.ts"
        assertTrue(stack.streamSources.add(channel.id, alternative, channel.streamUrl))
        val directory = File(stack.context.filesDir, "source_stability")
        val direct = Executor { it.run() }
        SourceHistory.open(
            File(directory, "profile_0_playlist_${channel.playlistId}.json"),
            executor = direct,
        ).record(
            channel.id,
            SourceObservation(alternative, SourceEvent.PLAYED),
            nowMs = 1L,
        )
        // A successful observation recorded under another playlist must not
        // influence this playlist's channel.
        SourceHistory.open(
            File(directory, "profile_0_playlist_999999.json"),
            executor = direct,
        ).record(
            channel.id,
            SourceObservation(alternative, SourceEvent.PLAYED),
            nowMs = 2L,
        )
        stack.settings.setActiveProfile(1L)

        val session = stack.playbackSession
        session.startStream(channel.id)
        assertTrue(awaitCondition { session.stream.value?.id == channel.id && session.player.value != null })
        assertTrue(
            awaitCondition {
                session.player.value?.activePlayer?.currentMediaItem
                    ?.localConfiguration?.uri?.toString() == channel.streamUrl
            },
        )
        assertTrue(session.sourceHistory.value.none { it.stats != null })
    }

    @Test
    fun `actual live observations update the bounded hashed history of the current channel`() = runBlocking {
        val channel = channels[0]
        val alternative = "http://127.0.0.1:1/alt.ts"
        assertTrue(stack.streamSources.add(channel.id, alternative, channel.streamUrl))
        val session = stack.playbackSession
        session.startStream(channel.id)
        assertTrue(awaitCondition { session.stream.value?.id == channel.id && session.player.value != null })

        val observer = session.player.value!!.onSourceObservation
        assertNotNull(observer)
        val callback = observer!!
        callback.invoke(
            SourceObservation(
                url = alternative,
                event = SourceEvent.PLAYED,
                width = 1280,
                height = 720,
                bitrateBps = 2_000_000,
                streamId = channel.id,
            ),
        )
        // A stale observation from another channel must not touch this one.
        callback.invoke(
            SourceObservation(
                url = channel.streamUrl,
                event = SourceEvent.FAILED,
                streamId = channel.id + 999,
            ),
        )

        assertTrue(
            awaitCondition {
                session.sourceHistory.value.any { entry ->
                    entry.index == 1 && entry.stats?.let { it.plays == 1 && it.failures == 0 } == true
                }
            },
        )
        val file = File(
            File(stack.context.filesDir, "source_stability"),
            "profile_0_playlist_${channel.playlistId}.json",
        )
        assertTrue("history was not persisted asynchronously", awaitCondition { file.exists() })
        val persisted = file.readText()
        assertFalse(persisted.contains("http"))
        assertFalse(persisted.contains("alt.ts"))
    }

    @Test
    fun `profile change while live clears previous source history immediately`() = runBlocking {
        val channel = channels[0]
        val alternative = "http://127.0.0.1:1/alt.ts"
        assertTrue(stack.streamSources.add(channel.id, alternative, channel.streamUrl))
        val file = File(
            File(stack.context.filesDir, "source_stability"),
            "profile_0_playlist_${channel.playlistId}.json",
        )
        val direct = Executor { it.run() }
        val store = SourceHistory.open(file, executor = direct)
        store.record(channel.id, SourceObservation(alternative, SourceEvent.PLAYED), nowMs = 1L)
        store.record(channel.id, SourceObservation(alternative, SourceEvent.PLAYED), nowMs = 2L)

        val session = stack.playbackSession
        session.startStream(channel.id)
        assertTrue(
            awaitCondition {
                session.stream.value?.id == channel.id &&
                    session.sourceHistory.value.any { it.index == 1 && it.stats?.plays == 2 }
            },
        )

        stack.settings.setActiveProfile(1L)
        assertTrue(
            awaitCondition {
                session.stream.value?.id == channel.id &&
                    session.sourceHistory.value.none { it.stats != null }
            },
        )
    }

    @Test
    fun `reload of the playing channel while a newer tune is pending keeps the newer tune`() {
        startFirst()
        val session = stack.playbackSession
        val second = channels[1]
        val third = channels[2]

        stack.queryExecutor.close()
        try {
            // The newer tune is held in its channel lookup: requested, not switched.
            session.startStream(second.id)
            // A decoding setting that truly needs a rebuild triggers reloadPlayer.
            session.setAudioDelay(120)
            // The reload released the player and parked on a gated query inside
            // its switch of the old channel, still holding the switch lock.
            assertTrue(
                "reload did not release the player for its rebuild",
                awaitCondition { session.player.value == null },
            )
        } finally {
            stack.queryExecutor.open()
        }

        // Settlement: the newer tune must be the one on screen.
        assertTrue(
            "newer tune lost: on screen ${session.stream.value?.id}, expected ${second.id}",
            awaitCondition { session.stream.value?.id == second.id },
        )
        assertTrue(awaitCondition { session.player.value != null })
        assertTrue(awaitCondition { session.channelList.value.size == 3 })

        // pendingTuneId must agree with the channel on screen: next advances from it.
        session.next()
        assertTrue(
            "next from ${second.id} landed on ${session.stream.value?.id}, expected ${third.id}",
            awaitCondition { session.stream.value?.id == third.id },
        )
        assertEquals(third.id, session.stream.value?.id)
    }

    @Test
    fun `a reload queued behind a newer tune does not replay the old channel`() {
        startFirst()
        val session = stack.playbackSession
        val second = channels[1]
        val third = channels[2]

        stack.queryExecutor.close()
        try {
            // First reload: releases the player and parks on a gated query
            // inside its switch, holding the switch lock for the old channel.
            session.setAudioDelay(100)
            assertTrue(awaitCondition { session.player.value == null })
            // The newer tune queues behind that reload; it has no lookup.
            session.zapTo(second)
            // Second reload: reads the still-published old channel and queues
            // behind the newer tune.
            session.setAudioDelay(200)
            // Deterministic fence: a background write first waits for the
            // second reload's value, then writes again. The DataStore actor is
            // FIFO, so when that later write returns, the second reload's
            // continuation is already posted to the main looper, whatever
            // order its own read and write ran in. Draining the looper then
            // queues its switch behind the newer tune.
            val fence = thread(name = "test-reload-fence") {
                runBlocking {
                    stack.settings.settings.first { it.audioDelayMs == 200 }
                    stack.settings.setAudioDelay(999)
                }
            }
            assertTrue("the reload fence did not finish", awaitCondition { !fence.isAlive })
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        } finally {
            stack.queryExecutor.open()
        }

        assertTrue(
            "the old channel replaced the newer tune: ${session.stream.value?.id}",
            awaitCondition { session.stream.value?.id == second.id },
        )
        assertTrue(
            "the skipped reload paused the newer tune",
            awaitCondition { session.player.value?.activePlayer?.playWhenReady == true },
        )
        session.next()
        assertTrue(
            "next did not advance from the newer tune",
            awaitCondition { session.stream.value?.id == third.id },
        )
    }

    @Test
    fun `rapid live switches keep source history of the latest channel`() = runBlocking {
        val first = channels[0]
        val second = channels[1]
        val firstAlternative = "http://127.0.0.1:1/first-alt.ts"
        val secondAlternative = "http://127.0.0.1:1/second-alt.ts"
        assertTrue(stack.streamSources.add(first.id, firstAlternative, first.streamUrl))
        assertTrue(stack.streamSources.add(second.id, secondAlternative, second.streamUrl))
        val directory = File(stack.context.filesDir, "source_stability")
        val direct = Executor { it.run() }
        val file = File(directory, "profile_0_playlist_${first.playlistId}.json")
        val history = SourceHistory.open(file, executor = direct)
        history.record(
            first.id,
            SourceObservation(firstAlternative, SourceEvent.PLAYED),
            nowMs = 1L,
        )
        history.record(
            first.id,
            SourceObservation(firstAlternative, SourceEvent.PLAYED),
            nowMs = 2L,
        )
        history.record(
            first.id,
            SourceObservation(firstAlternative, SourceEvent.PLAYED),
            nowMs = 3L,
        )
        history.record(
            second.id,
            SourceObservation(secondAlternative, SourceEvent.PLAYED),
            nowMs = 4L,
        )

        val session = stack.playbackSession
        session.startStream(first.id)
        assertTrue(
            awaitCondition {
                session.stream.value?.id == first.id &&
                    session.sourceHistory.value.any { it.index == 1 && it.stats?.plays == 3 } &&
                    session.sourceHistory.value.none { it.stats?.plays == 1 }
            },
        )

        session.startStream(second.id)
        assertTrue(
            awaitCondition {
                session.stream.value?.id == second.id &&
                    session.sourceHistory.value.any { it.index == 1 && it.stats?.plays == 1 } &&
                    session.sourceHistory.value.none { it.stats?.plays == 3 }
            },
        )

        session.startStream(first.id)
        assertTrue(
            awaitCondition {
                session.stream.value?.id == first.id &&
                    session.sourceHistory.value.any { it.index == 1 && it.stats?.plays == 3 } &&
                    session.sourceHistory.value.none { it.stats?.plays == 1 }
            },
        )
    }
}
