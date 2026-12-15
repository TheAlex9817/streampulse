package com.iptvplayer.feature.player

import androidx.lifecycle.SavedStateHandle
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.playback.NowPlaying
import com.iptvplayer.core.playback.PlaybackHandle
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.awaitCondition
import com.iptvplayer.testsupport.callOnClearedForTest
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * Ownership tests for the shared [PlaybackHandle] and for the presenter that
 * views the app-scoped playback session: the newest installed owner wins, stale
 * owners cannot clobber its state, and a player presenter never installs or
 * clears the session's handle on its own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackHandleOwnershipTest {

    private lateinit var stack: TestStack
    private lateinit var channel: Stream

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
                    name = "News",
                    streamUrl = "http://127.0.0.1:1/news.ts",
                ),
            ),
        )
        channel = stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE).single()
        clearHandle()
    }

    @After
    fun tearDown() {
        clearHandle()
        stack.close()
    }

    private fun clearHandle() {
        val cleanup = PlaybackHandle.install(
            PlaybackHandle.Actions(
                play = {},
                pause = {},
                next = {},
                previous = {},
            ),
        ) { 0L }
        cleanup.release()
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

    private fun actions() = PlaybackHandle.Actions(
        play = {},
        pause = {},
        next = {},
        previous = {},
    )

    @Test
    fun `constructing a presenter does not install the handle`() {
        playerViewModel()
        assertNull(PlaybackHandle.actions)
    }

    @Test
    fun `explicit start installs the session handle and clearing the presenter keeps the session alive`() {
        val viewModel = playerViewModel()
        viewModel.zapTo(channel)
        assertTrue(
            "session did not start",
            awaitCondition { stack.playbackSession.stream.value?.id == channel.id },
        )
        assertTrue(
            "session did not create its player",
            awaitCondition { stack.playbackSession.player.value != null },
        )
        val installed = PlaybackHandle.actions
        assertNotNull(installed)
        val player = stack.playbackSession.player.value
        assertNotNull(player)

        // Navigation/configuration clears the presenter but the session survives.
        viewModel.callOnClearedForTest()

        assertSame(installed, PlaybackHandle.actions)
        assertEquals(channel.id, stack.playbackSession.stream.value?.id)
        assertNotNull(stack.playbackSession.player.value)

        stack.playbackSession.stop()
        assertTrue(awaitCondition { PlaybackHandle.actions == null })
        assertNull(stack.playbackSession.player.value)
        assertNull(stack.playbackSession.stream.value)
    }

    @Test
    fun `two presenters share one session owner and a stale presenter cannot clear it`() {
        val first = playerViewModel()
        val second = playerViewModel()
        first.zapTo(channel)
        assertTrue(awaitCondition { stack.playbackSession.stream.value?.id == channel.id })
        val activeActions = PlaybackHandle.actions
        assertNotNull(activeActions)

        second.callOnClearedForTest()

        assertSame(activeActions, PlaybackHandle.actions)
        assertTrue(stack.playbackSession.isActive)

        first.callOnClearedForTest()
        assertSame(activeActions, PlaybackHandle.actions)
        assertTrue(stack.playbackSession.isActive)

        stack.playbackSession.stop()
        assertTrue(awaitCondition { PlaybackHandle.actions == null })
    }

    @Test
    fun `session commands are rejected off the main thread`() {
        val failure = AtomicReference<Throwable?>()
        val thread = Thread {
            try {
                stack.playbackSession.pause()
            } catch (error: Throwable) {
                failure.set(error)
            }
        }
        thread.start()
        thread.join()

        assertTrue(failure.get() is IllegalStateException)
    }

    @Test
    fun `a second install wins and a stale owner cannot overwrite or release it`() {
        val firstNow = NowPlaying(1, "Old", "http://127.0.0.1/1.ts", StreamKind.LIVE)
        val secondNow = NowPlaying(2, "New", "http://127.0.0.1/2.ts", StreamKind.SERIES)

        val first = PlaybackHandle.install(actions()) { 111L }
        first.setPlaying(true)
        first.setNowPlaying(firstNow)
        assertTrue(first.isActive)

        val second = PlaybackHandle.install(actions()) { 222L }
        assertFalse(first.isActive)
        assertTrue(second.isActive)
        assertFalse("a new install starts from a clean transport state", PlaybackHandle.playing.value)
        assertNull(PlaybackHandle.nowPlaying.value)
        assertEquals(222L, PlaybackHandle.positionMs())

        second.setPlaying(true)
        second.setNowPlaying(secondNow)
        val secondActions = PlaybackHandle.actions

        // Every stale-owner mutation is a no-op, including a late onCleared.
        first.setPlaying(false)
        first.setNowPlaying(firstNow)
        first.setPositionMs { 999L }
        first.release()

        assertSame(secondActions, PlaybackHandle.actions)
        assertTrue(PlaybackHandle.playing.value)
        assertEquals(secondNow, PlaybackHandle.nowPlaying.value)
        assertEquals(222L, PlaybackHandle.positionMs())

        second.release()
        assertNull(PlaybackHandle.actions)
        assertFalse(PlaybackHandle.playing.value)
        assertNull(PlaybackHandle.nowPlaying.value)
        assertEquals(0L, PlaybackHandle.positionMs())
    }

    @Test
    fun `owner mutations are rejected off the main thread`() {
        val owner = PlaybackHandle.install(actions()) { 42L }
        val failure = AtomicReference<Throwable?>()
        val thread = Thread {
            try {
                owner.setPlaying(true)
            } catch (error: Throwable) {
                failure.set(error)
            }
        }
        thread.start()
        thread.join()

        assertTrue(failure.get() is IllegalStateException)
        assertFalse(PlaybackHandle.playing.value)
        assertTrue(owner.isActive)
        owner.release()
    }
}
