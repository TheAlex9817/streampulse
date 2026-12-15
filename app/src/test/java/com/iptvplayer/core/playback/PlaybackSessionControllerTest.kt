package com.iptvplayer.core.playback

import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.awaitCondition
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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
}
