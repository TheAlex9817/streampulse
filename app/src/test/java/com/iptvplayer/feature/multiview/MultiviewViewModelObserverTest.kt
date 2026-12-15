package com.iptvplayer.feature.multiview

import androidx.lifecycle.SavedStateHandle
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.player.PlaybackStatus
import com.iptvplayer.core.player.PlayerState
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.awaitCondition
import com.iptvplayer.testsupport.callOnClearedForTest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Replacing the focused tile swaps its player; the PiP observer must follow
 * the new player instead of listening to the released one forever.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MultiviewViewModelObserverTest {

    private lateinit var stack: TestStack
    private lateinit var first: Stream
    private lateinit var second: Stream

    @Before
    fun setUp() = runBlocking {
        stack = TestStack()
        stack.settings.setTimeshiftEnabled(false)
        val playlistId = stack.db.playlistDao().insert(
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

    @Suppress("UNCHECKED_CAST")
    private fun setPlayerState(player: IptvPlayer, state: PlayerState) {
        val field = IptvPlayer::class.java.getDeclaredField("_state")
        field.isAccessible = true
        (field.get(player) as MutableStateFlow<PlayerState>).value = state
    }

    @Test
    fun `replacing the active tile observes the new player`() = runBlocking {
        val viewModel = MultiviewViewModel(
            savedStateHandle = SavedStateHandle(),
            catalog = stack.catalog,
            playlists = stack.playlists,
            playerFactory = stack.playerFactory,
            pipController = stack.pip,
            playbackSession = stack.playbackSession,
            settings = stack.settings,
            context = stack.context,
        )
        try {
            assertTrue(
                "mosaic did not restore",
                awaitCondition { viewModel.slots.value.getOrNull(0)?.stream?.id == first.id },
            )
            val oldPlayer = viewModel.slots.value[0]!!.player
            setPlayerState(oldPlayer, PlayerState(status = PlaybackStatus.Playing, videoWidth = 640, videoHeight = 480))
            assertTrue(
                "old player state was not observed",
                awaitCondition {
                    val ratio = stack.pip.state.value.aspectRatio
                    kotlin.math.abs(ratio.numerator.toFloat() / ratio.denominator - 4f / 3f) < 0.02f
                },
            )

            viewModel.put(second, 0)
            assertTrue(
                "tile was not replaced",
                awaitCondition { viewModel.slots.value.getOrNull(0)?.stream?.id == second.id },
            )
            val newPlayer = viewModel.slots.value[0]!!.player
            setPlayerState(newPlayer, PlayerState(status = PlaybackStatus.Playing, videoWidth = 1280, videoHeight = 720))

            assertTrue(
                "the PiP observer stayed attached to the released player",
                awaitCondition(timeoutMs = 2_000) {
                    val ratio = stack.pip.state.value.aspectRatio
                    kotlin.math.abs(ratio.numerator.toFloat() / ratio.denominator - 16f / 9f) < 0.02f
                },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `fullscreen hands the tile player to the app session and restores on return`() = runBlocking {
        val viewModel = MultiviewViewModel(
            savedStateHandle = SavedStateHandle(),
            catalog = stack.catalog,
            playlists = stack.playlists,
            playerFactory = stack.playerFactory,
            pipController = stack.pip,
            playbackSession = stack.playbackSession,
            settings = stack.settings,
            context = stack.context,
        )
        try {
            assertTrue(
                "mosaic did not restore",
                awaitCondition { viewModel.slots.value.getOrNull(0)?.stream?.id == first.id },
            )
            val tilePlayer = viewModel.slots.value[0]!!.player

            val handed = viewModel.handoffFullscreen(0)

            assertEquals(first.id, handed?.id)
            assertTrue(
                "the session did not take the handed-off stream",
                awaitCondition { stack.playbackSession.stream.value?.id == first.id },
            )
            org.junit.Assert.assertSame(
                "fullscreen must reuse the tile player instead of a second owner",
                tilePlayer,
                stack.playbackSession.player.value,
            )
            assertTrue("handoff must release the mosaic slots", viewModel.slots.value.all { it == null })

            viewModel.restoreAfterHandoff()
            assertTrue(
                "mosaic did not rebuild after returning from fullscreen",
                awaitCondition { viewModel.slots.value.getOrNull(0)?.stream?.id == first.id },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }
}
