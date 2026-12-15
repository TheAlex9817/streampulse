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

    @Test
    fun `next and previous wrap around the cached channel list`() = runBlocking {
        val viewModel = PlayerViewModel(
            savedStateHandle = SavedStateHandle(),
            catalog = stack.catalog,
            epg = stack.epg,
            series = stack.series,
            recording = stack.recording,
            playerFactory = stack.playerFactory,
            pipController = stack.pip,
            history = stack.history,
            floatingPrefs = stack.floatingPrefs,
            settings = stack.settings,
            playlists = stack.playlists,
            reminderSwitcher = stack.reminderSwitcher,
            streamSources = stack.streamSources,
            streamStats = stack.streamStats,
            accountRefresher = stack.accountRefresher,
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
