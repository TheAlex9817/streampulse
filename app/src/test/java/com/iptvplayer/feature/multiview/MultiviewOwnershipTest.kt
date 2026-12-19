package com.iptvplayer.feature.multiview

import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.awaitCondition
import com.iptvplayer.testsupport.callOnClearedForTest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Player ownership across asynchronous mosaic rebuilds.
 *
 * A restore reads the catalogue and opens players across several suspension
 * points. Anything the viewer changes meanwhile must neither be overwritten by
 * the late restore nor turn into a player nobody will ever release.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MultiviewOwnershipTest {

    private lateinit var stack: TestStack
    private var playlistId: Long = 0L
    private lateinit var first: Stream
    private lateinit var second: Stream

    @Before
    fun setUp() = runBlocking {
        stack = TestStack()
        playlistId = stack.db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.M3U, url = "http://host/list.m3u"),
        )
        stack.db.catalogDao().insertStreams(
            listOf(
                Stream(
                    playlistId = playlistId,
                    kind = StreamKind.LIVE,
                    uid = "u1",
                    name = "One",
                    streamUrl = "http://127.0.0.1:1/one.ts",
                    sortIndex = 0,
                ),
                Stream(
                    playlistId = playlistId,
                    kind = StreamKind.LIVE,
                    uid = "u2",
                    name = "Two",
                    streamUrl = "http://127.0.0.1:1/two.ts",
                    sortIndex = 1,
                ),
            ),
        )
        val streams = stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE)
        first = streams[0]
        second = streams[1]
        stack.settings.setMultiviewLayout("1x1")
        stack.settings.setMultiviewChannels(first.id.toString())
    }

    @After
    fun tearDown() {
        stack.close()
    }

    private fun viewModel() = MultiviewViewModel(
        savedStateHandle = SavedStateHandle(),
        catalog = stack.catalog,
        playlists = stack.playlists,
        playerFactory = stack.playerFactory,
        pipController = stack.pip,
        playbackSession = stack.playbackSession,
        settings = stack.settings,
        parentalGate = stack.parentalGate,
        context = stack.context,
    )

    /** [IptvPlayer.release] is guarded by a private flag; the test reads it. */
    private fun isReleased(player: IptvPlayer): Boolean {
        val field = IptvPlayer::class.java.getDeclaredField("released")
        field.isAccessible = true
        return field.getBoolean(player)
    }

    /**
     * Hands the only pane to the fullscreen session, then starts a restore and
     * holds it inside its playlist read, so the test decides what happens while
     * it is in flight.
     */
    private suspend fun handOffAndHoldRestore(viewModel: MultiviewViewModel) {
        assertTrue(
            "mosaic did not restore",
            awaitCondition { viewModel.slots.value.getOrNull(0)?.stream?.id == first.id },
        )
        val handedPlayer = viewModel.slots.value[0]!!.player
        assertEquals(first.id, viewModel.handoffFullscreen(0)?.id)
        assertTrue(
            "handoff was not adopted by the session",
            awaitCondition { stack.playbackSession.player.value === handedPlayer },
        )
        stack.queryExecutor.close()
        viewModel.restoreAfterHandoff()
        // Run the restore up to its gated playlist read; nothing is built yet.
        shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * Drains the main looper for a bounded window while checking [check] after
     * every drain. An unguarded restore publishes inside this window, so a
     * violated invariant is caught deterministically instead of sampled.
     */
    private fun assertHoldsWhileMainSettles(check: () -> Unit) {
        val deadline = System.currentTimeMillis() + 2_000
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            check()
            Thread.sleep(10)
        }
    }

    @Test
    fun `a restore in flight does not orphan the pane put after handoff`() = runBlocking {
        val viewModel = viewModel()
        try {
            handOffAndHoldRestore(viewModel)

            viewModel.put(second, 0)
            assertTrue(
                "put did not publish its pane",
                awaitCondition { viewModel.slots.value.getOrNull(0)?.stream?.id == second.id },
            )
            val putPlayer = viewModel.slots.value[0]!!.player

            stack.queryExecutor.open()
            val seen = mutableSetOf(putPlayer)
            assertHoldsWhileMainSettles {
                seen += viewModel.slots.value.mapNotNull { it?.player }
                val present = viewModel.slots.value.mapNotNull { it?.player }.toSet()
                val leaked = seen.filter { it !in present && !isReleased(it) }
                assertTrue("players leaked by a late restore: $leaked", leaked.isEmpty())
                assertSame(
                    "the viewer's pick was overwritten by a late restore",
                    putPlayer,
                    viewModel.slots.value.getOrNull(0)?.player,
                )
            }
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    /**
     * Stopping the screen only pauses the panes that exist at that moment. A
     * restore still opening players finishes afterwards, and those must not
     * start decoding in the background either.
     */
    @Test
    fun `a restore finishing while stopped does not start hidden playback`() = runBlocking {
        val viewModel = viewModel()
        try {
            handOffAndHoldRestore(viewModel)

            viewModel.pauseAll()
            stack.queryExecutor.open()
            assertTrue(
                "the held restore did not publish",
                awaitCondition { viewModel.slots.value.any { it != null } },
            )
            assertTrue(
                "panes opened while the screen is stopped must not play",
                viewModel.slots.value.filterNotNull().all {
                    !it.player.activePlayer.playWhenReady
                },
            )

            viewModel.resumeAll()
            assertTrue(
                "resuming must bring back the intended playback",
                viewModel.slots.value.filterNotNull().all {
                    it.player.activePlayer.playWhenReady
                },
            )
            // The record is consumed: a second resume must not restart a pane
            // the viewer paused after the first one.
            val pane = viewModel.slots.value.first { it != null }!!.player
            pane.activePlayer.pause()
            viewModel.resumeAll()
            assertFalse(
                "a second resume restarted a viewer pause",
                pane.activePlayer.playWhenReady,
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    /**
     * Leaving PiP gives back the panes PiP paused, but not while the screen is
     * stopped: the window is gone and nothing may play hidden.
     */
    @Test
    fun `leaving pip while stopped does not resume the panes pip paused`() = runBlocking {
        stack.settings.setMultiviewLayout("1x2")
        stack.settings.setMultiviewChannels("${first.id},${second.id}")
        val viewModel = viewModel()
        try {
            assertTrue(
                "two-pane mosaic did not restore",
                awaitCondition { viewModel.slots.value.size == 2 && viewModel.slots.value.all { it != null } },
            )
            viewModel.toggleAudioPin(1)

            viewModel.setPipMode(true)
            assertNull("the audio pin cannot survive PiP", viewModel.audioPin.value)
            viewModel.pauseAll()
            viewModel.setPipMode(false)

            assertTrue(
                "panes paused by PiP must stay paused while the screen is stopped",
                viewModel.slots.value.filterNotNull().all {
                    !it.player.activePlayer.playWhenReady
                },
            )

            viewModel.resumeAll()
            assertTrue(
                "resume must bring every intended pane back exactly once",
                viewModel.slots.value.filterNotNull().all {
                    it.player.activePlayer.playWhenReady
                },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `a restore in flight does not undo the layout the viewer picked`() = runBlocking {
        stack.settings.setMultiviewLayout("1x2")
        stack.settings.setMultiviewChannels("${first.id},${second.id}")
        val viewModel = viewModel()
        try {
            handOffAndHoldRestore(viewModel)

            viewModel.setLayout(MultiviewLayout.Single)
            assertEquals(MultiviewLayout.Single, viewModel.layout.value)

            stack.queryExecutor.open()
            assertHoldsWhileMainSettles {
                assertEquals(
                    "the viewer's layout was overwritten by a late restore",
                    MultiviewLayout.Single,
                    viewModel.layout.value,
                )
            }
        } finally {
            viewModel.callOnClearedForTest()
        }
    }
}
