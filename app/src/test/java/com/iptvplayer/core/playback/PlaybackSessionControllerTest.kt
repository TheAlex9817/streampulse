package com.iptvplayer.core.playback

import android.os.Looper
import com.iptvplayer.core.data.model.Category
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
}
