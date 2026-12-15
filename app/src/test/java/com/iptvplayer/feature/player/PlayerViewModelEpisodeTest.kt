package com.iptvplayer.feature.player

import androidx.lifecycle.SavedStateHandle
import com.iptvplayer.core.data.model.Episode
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.awaitCondition
import com.iptvplayer.testsupport.callOnClearedForTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Switching to an episode must retire the previous live channel and its
 * asynchronous work instead of leaving stale channel state on screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayerViewModelEpisodeTest {

    private lateinit var stack: TestStack
    private lateinit var live: Stream
    private lateinit var episode: Episode

    @Before
    fun setUp() = runBlocking {
        stack = TestStack()
        stack.settings.setTimeshiftEnabled(false)
        val playlistId = stack.db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.XTREAM, url = "http://panel"),
        )
        stack.db.catalogDao().insertStreams(
            listOf(
                Stream(
                    playlistId = playlistId,
                    kind = StreamKind.LIVE,
                    uid = "live:1",
                    name = "News",
                    streamUrl = "http://127.0.0.1:1/news.ts",
                ),
                Stream(
                    playlistId = playlistId,
                    kind = StreamKind.SERIES,
                    uid = "series:2",
                    name = "Show",
                    streamUrl = "http://127.0.0.1:1/show",
                ),
            ),
        )
        live = stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE).single()
        val series = stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.SERIES).single()
        stack.db.catalogDao().insertEpisodes(
            listOf(
                Episode(
                    playlistId = playlistId,
                    streamId = series.id,
                    season = 1,
                    episodeNumber = 1,
                    title = "Pilot",
                    streamUrl = "http://127.0.0.1:1/pilot.mp4",
                ),
            ),
        )
        episode = stack.series.episodes(series.id).first().single()
    }

    @After
    fun tearDown() {
        stack.close()
    }

    @Test
    fun `switching to an episode clears the previous live stream`() = runBlocking {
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
            viewModel.zapTo(live)
            assertTrue("live zapping did not set the stream", awaitCondition { viewModel.stream.value?.id == live.id })
            assertNotNull(viewModel.stream.value)

            viewModel.zapToEpisode(episode)
            assertTrue(
                "episode switch did not start",
                awaitCondition { viewModel.episode.value?.id == episode.id },
            )

            assertNull(
                "episode playback must clear the previous live stream",
                viewModel.stream.value,
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }
}
