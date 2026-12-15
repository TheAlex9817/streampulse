package com.iptvplayer.core.playback

import android.content.Intent
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.player.PlaybackStatus
import com.iptvplayer.core.player.PlayerState
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.awaitCondition
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * The background service is the bridge between the system media controls and
 * the app-scoped playback session: every button reaches the session's player
 * and a title becomes a media notification.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackServiceTest {

    private lateinit var stack: TestStack
    private lateinit var service: PlaybackService
    private lateinit var channels: List<Stream>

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
                    uid = "live:1",
                    name = "One",
                    streamUrl = "http://127.0.0.1:1/one.ts",
                    sortIndex = 0,
                ),
                Stream(
                    playlistId = playlistId,
                    kind = StreamKind.LIVE,
                    uid = "live:2",
                    name = "Two",
                    streamUrl = "http://127.0.0.1:1/two.ts",
                    sortIndex = 1,
                ),
            ),
        )
        channels = stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE)
        service = Robolectric.buildService(PlaybackService::class.java).create().get()
        service.sessionOverride = stack.playbackSession
    }

    @After
    fun tearDown() {
        service.onDestroy()
        stack.close()
    }

    private fun command(action: String) = service.onStartCommand(Intent(action), 0, 1)

    private fun startSession() {
        stack.playbackSession.startStream(channels[0].id)
        assertTrue(
            "session did not create its player",
            awaitCondition { stack.playbackSession.player.value != null },
        )
        assertTrue(
            "channel list did not load",
            awaitCondition { stack.playbackSession.channelList.value.size == 2 },
        )
        // The player starts pulling from an unreachable loopback URL; give its
        // state a beat to settle before issuing commands.
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    @Suppress("UNCHECKED_CAST")
    private fun publishPlayerStatus(session: PlaybackSessionController, status: PlaybackStatus) {
        val iptv = session.player.value!!
        val field = IptvPlayer::class.java.getDeclaredField("_state")
        field.isAccessible = true
        val state = (field.get(iptv) as MutableStateFlow<PlayerState>).value
        (field.get(iptv) as MutableStateFlow<PlayerState>).value = state.copy(status = status)
    }

    @Test
    fun `the transport buttons reach the session player`() {
        startSession()
        val session = stack.playbackSession
        val player = session.player.value!!.activePlayer
        session.pause()
        assertTrue(awaitCondition { !player.playWhenReady })

        publishPlayerStatus(session, PlaybackStatus.Playing)
        assertTrue(awaitCondition { session.playing.value })
        command(PlaybackService.ACTION_TOGGLE)
        assertTrue("toggle did not pause the session player", awaitCondition { !player.playWhenReady })

        publishPlayerStatus(session, PlaybackStatus.Paused)
        assertTrue(awaitCondition { !session.playing.value })
        command(PlaybackService.ACTION_TOGGLE)
        assertTrue("toggle did not resume the session player", awaitCondition { player.playWhenReady })
    }

    @Test
    fun `skip buttons zap the session channel list`() {
        startSession()
        assertEquals(channels[0].id, stack.playbackSession.stream.value?.id)

        command(PlaybackService.ACTION_NEXT)
        assertTrue(
            "next did not move to the second channel",
            awaitCondition { stack.playbackSession.stream.value?.id == channels[1].id },
        )

        command(PlaybackService.ACTION_PREVIOUS)
        assertTrue(
            "previous did not wrap back to the first channel",
            awaitCondition { stack.playbackSession.stream.value?.id == channels[0].id },
        )
    }

    @Test
    fun `a title goes foreground with a media notification`() {
        service.onStartCommand(
            Intent().putExtra(PlaybackService.EXTRA_TITLE, "Racing vs Deportivo"),
            0,
            1,
        )

        val notification = Shadows.shadowOf(service).lastForegroundNotification
        assertNotNull(notification)
        assertEquals(PlaybackService.CHANNEL_ID, notification.channelId)
        assertEquals(
            "Racing vs Deportivo",
            notification.extras.getCharSequence("android.text")?.toString(),
        )
    }
}
