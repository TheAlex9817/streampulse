package com.iptvplayer.feature.player

import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.player.PlaybackStatus
import com.iptvplayer.core.playback.PlaybackService
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.awaitCondition
import com.iptvplayer.testsupport.callOnClearedForTest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Floating windows are secondary decoders, not background players: they stop
 * when the screen is not visible or the picture is in PiP, and only the ones
 * that were playing come back. The main channel keeps its own background
 * policy, which this presenter must not change.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FloatingLifecycleTest {

    private lateinit var stack: TestStack
    private lateinit var channels: List<Stream>

    @Before
    fun setUp() = runBlocking {
        stack = TestStack()
        stack.settings.setTimeshiftEnabled(false)
        val playlistId = stack.db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.XTREAM, url = "http://panel"),
        )
        stack.db.catalogDao().insertStreams(
            (1..3).map { index ->
                Stream(
                    playlistId = playlistId,
                    kind = StreamKind.LIVE,
                    uid = "live:$index",
                    name = "Channel $index",
                    streamUrl = "http://127.0.0.1:1/$index.ts",
                    channelNumber = index,
                    sortIndex = index,
                )
            },
        )
        channels = stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE)
    }

    @After
    fun tearDown() {
        stack.close()
    }

    private fun playerViewModel() = PlayerViewModel(
        savedStateHandle = SavedStateHandle(),
        session = stack.playbackSession,
        catalog = stack.catalog,
        recording = stack.recording,
        playerFactory = stack.playerFactory,
        floatingPrefs = stack.floatingPrefs,
        settings = stack.settings,
        reminderSwitcher = stack.reminderSwitcher,
        context = stack.context,
    )

    private fun settleMain(ms: Long = 120) {
        val deadline = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    private fun playMain(viewModel: PlayerViewModel) {
        viewModel.zapTo(channels[0])
        assertTrue(awaitCondition { viewModel.stream.value?.id == channels[0].id })
        assertTrue(awaitCondition { viewModel.player.value != null })
    }

    private fun addWindow(viewModel: PlayerViewModel, stream: Stream) {
        val before = viewModel.floating.value.size
        viewModel.addFloating(stream)
        assertTrue(awaitCondition { viewModel.floating.value.size == before + 1 })
    }

    @Test
    fun `backgrounding pauses floating windows and foregrounding resumes them`() = runBlocking {
        val viewModel = playerViewModel()
        try {
            playMain(viewModel)
            addWindow(viewModel, channels[1])
            val floatingPlayer = viewModel.floating.value.single().player
            assertTrue(floatingPlayer.activePlayer.playWhenReady)

            viewModel.onBackground()
            assertFalse(floatingPlayer.activePlayer.playWhenReady)

            viewModel.onForeground()
            assertTrue(awaitCondition { floatingPlayer.activePlayer.playWhenReady })
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `a window requested while backgrounded starts only when the app returns`() = runBlocking {
        val viewModel = playerViewModel()
        try {
            playMain(viewModel)
            viewModel.onBackground()

            addWindow(viewModel, channels[1])
            val floatingPlayer = viewModel.floating.value.single().player
            assertFalse(floatingPlayer.activePlayer.playWhenReady)
            // Never started: no connection is opened for a window nobody sees.
            assertEquals(PlaybackStatus.Idle, floatingPlayer.state.value.status)

            viewModel.onForeground()
            assertTrue(awaitCondition { floatingPlayer.activePlayer.playWhenReady })
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `a window requested while in PiP starts only when the picture returns`() = runBlocking {
        val viewModel = playerViewModel()
        try {
            playMain(viewModel)
            viewModel.setFloatingPaused(true)

            addWindow(viewModel, channels[1])
            val floatingPlayer = viewModel.floating.value.single().player
            assertFalse(floatingPlayer.activePlayer.playWhenReady)
            assertEquals(PlaybackStatus.Idle, floatingPlayer.state.value.status)

            viewModel.setFloatingPaused(false)
            assertTrue(awaitCondition { floatingPlayer.activePlayer.playWhenReady })
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `a paused floating window stays paused after a PiP round trip`() = runBlocking {
        val viewModel = playerViewModel()
        try {
            playMain(viewModel)
            addWindow(viewModel, channels[1])
            addWindow(viewModel, channels[2])
            val playing = viewModel.floating.value[0].player
            val paused = viewModel.floating.value[1].player
            paused.activePlayer.pause()
            assertFalse(paused.activePlayer.playWhenReady)

            viewModel.setFloatingPaused(true)
            assertFalse(playing.activePlayer.playWhenReady)
            assertFalse(paused.activePlayer.playWhenReady)

            viewModel.setFloatingPaused(false)
            assertTrue(awaitCondition { playing.activePlayer.playWhenReady })
            assertFalse(paused.activePlayer.playWhenReady)
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `foregrounding while still in PiP keeps floating windows paused`() = runBlocking {
        val viewModel = playerViewModel()
        try {
            playMain(viewModel)
            addWindow(viewModel, channels[1])
            val floatingPlayer = viewModel.floating.value.single().player
            viewModel.setFloatingPaused(true)

            viewModel.onBackground()
            viewModel.onForeground()

            assertFalse(floatingPlayer.activePlayer.playWhenReady)
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `a demoted channel follows the background policy like any floating window`() = runBlocking {
        val viewModel = playerViewModel()
        try {
            playMain(viewModel)
            addWindow(viewModel, channels[1])
            viewModel.promoteFloating(0)
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[1].id })
            settleMain()
            val demoted = viewModel.floating.value.single().player

            viewModel.onBackground()
            assertFalse(demoted.activePlayer.playWhenReady)

            viewModel.onForeground()
            assertTrue(awaitCondition { demoted.activePlayer.playWhenReady })
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `background audio keeps the primary playing while floating windows pause`() = runBlocking {
        stack.settings.setBackgroundAudio(true)
        val app = Shadows.shadowOf(RuntimeEnvironment.getApplication())
        val viewModel = playerViewModel()
        try {
            playMain(viewModel)
            assertTrue(
                awaitCondition {
                    app.nextStartedService?.component?.className == PlaybackService::class.java.name
                },
            )
            val main = viewModel.player.value!!
            addWindow(viewModel, channels[1])
            val floatingPlayer = viewModel.floating.value.single().player

            viewModel.onBackground()
            // The primary keeps its background audio; only the muted secondary
            // windows stop decoding.
            assertTrue(main.activePlayer.playWhenReady)
            assertFalse(floatingPlayer.activePlayer.playWhenReady)

            viewModel.onForeground()
            assertTrue(awaitCondition { floatingPlayer.activePlayer.playWhenReady })
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `zapping the main channel leaves the floating windows playing`() = runBlocking {
        val viewModel = playerViewModel()
        try {
            playMain(viewModel)
            addWindow(viewModel, channels[1])
            val floatingPlayer = viewModel.floating.value.single().player

            viewModel.zapTo(channels[2])
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[2].id })

            assertTrue(floatingPlayer.activePlayer.playWhenReady)
            assertEquals(1, viewModel.floating.value.size)
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `closing a suspended window leaves the remaining ones resumable`() = runBlocking {
        val viewModel = playerViewModel()
        try {
            playMain(viewModel)
            addWindow(viewModel, channels[1])
            addWindow(viewModel, channels[2])
            viewModel.setFloatingPaused(true)

            viewModel.removeFloating(0)
            viewModel.setFloatingPaused(false)

            assertEquals(1, viewModel.floating.value.size)
            assertTrue(
                awaitCondition { viewModel.floating.value.single().player.activePlayer.playWhenReady },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }
}
