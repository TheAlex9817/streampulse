package com.iptvplayer.feature.live

import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.callOnClearedForTest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Resume may open the last channel once: the screen used to run two effects
 * backed by two independent flags, so the channel opened twice.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveTvViewModelResumeTest {

    private lateinit var stack: TestStack
    private var streamId = 0L

    @Before
    fun setUp() = runBlocking {
        stack = TestStack()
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
                    streamUrl = "http://host/1.ts",
                ),
            ),
        )
        streamId = stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE).single().id
        stack.settings.setResumeLastChannel(true)
        stack.settings.setLastChannel(streamId)
    }

    @After
    fun tearDown() {
        stack.close()
    }

    @Test
    fun `the resume channel is offered exactly once`() = runBlocking {
        val viewModel = LiveTvViewModel(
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
        try {
            val first = viewModel.channelToResume()
            val second = viewModel.streamToResume()

            assertEquals(streamId, first?.id)
            assertNull("the second resume path must not reopen the same channel", second)
        } finally {
            viewModel.callOnClearedForTest()
        }
    }
}
