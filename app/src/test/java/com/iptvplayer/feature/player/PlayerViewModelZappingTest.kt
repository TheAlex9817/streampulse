package com.iptvplayer.feature.player

import androidx.lifecycle.SavedStateHandle
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.awaitCondition
import com.iptvplayer.testsupport.callOnClearedForTest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Next/previous zapping must follow playlist order and wrap at both ends after
 * the channel list is loaded and reused across switches.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayerViewModelZappingTest {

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

    @Test
    fun `promoting a floating channel transfers the main volume and mutes the demoted player`() = runBlocking {
        val viewModel = playerViewModel()
        try {
            viewModel.zapTo(channels[0])
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[0].id })
            assertTrue(awaitCondition { viewModel.player.value != null })
            val oldMainPlayer = viewModel.player.value!!
            viewModel.setVolume(0.35f)
            assertEquals(0.35f, oldMainPlayer.activePlayer.volume, 0.0001f)

            viewModel.addFloating(channels[1])
            assertTrue(awaitCondition { viewModel.floating.value.size == 1 })
            val promotedPlayer = viewModel.floating.value.single().player

            viewModel.promoteFloating(0)
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[1].id })

            assertSame(promotedPlayer, viewModel.player.value)
            assertEquals(0.35f, promotedPlayer.activePlayer.volume, 0.0001f)
            assertSame(oldMainPlayer, viewModel.floating.value.single().player)
            assertEquals(0f, oldMainPlayer.activePlayer.volume, 0.0001f)
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `promoting a floating channel preserves a muted main volume`() = runBlocking {
        val viewModel = playerViewModel()
        try {
            viewModel.zapTo(channels[0])
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[0].id })
            assertTrue(awaitCondition { viewModel.player.value != null })
            val oldMainPlayer = viewModel.player.value!!
            viewModel.setVolume(0f)
            assertEquals(0f, oldMainPlayer.activePlayer.volume, 0.0001f)

            viewModel.addFloating(channels[1])
            assertTrue(awaitCondition { viewModel.floating.value.size == 1 })
            val promotedPlayer = viewModel.floating.value.single().player

            viewModel.promoteFloating(0)
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[1].id })

            assertSame(promotedPlayer, viewModel.player.value)
            assertEquals(0f, promotedPlayer.activePlayer.volume, 0.0001f)
            assertEquals(0f, oldMainPlayer.activePlayer.volume, 0.0001f)
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `next and previous wrap around the cached channel list`() = runBlocking {
        val viewModel = PlayerViewModel(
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
        try {
            viewModel.zapTo(channels[1])
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[1].id })
            assertTrue(awaitCondition { viewModel.channelList.value.size == 3 })

            viewModel.next()
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[2].id })

            viewModel.next()
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[0].id })

            viewModel.previous()
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[2].id })

            assertEquals(channels.map { it.id }, viewModel.channelList.value.map { it.id })
        } finally {
            viewModel.callOnClearedForTest()
        }
    }
}
