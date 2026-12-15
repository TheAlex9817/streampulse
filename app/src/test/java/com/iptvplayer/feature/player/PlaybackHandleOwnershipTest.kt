package com.iptvplayer.feature.player

import androidx.lifecycle.SavedStateHandle
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.playback.NowPlaying
import com.iptvplayer.core.playback.PlaybackHandle
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.callOnClearedForTest
import java.util.concurrent.atomic.AtomicReference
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
 * Ownership tests for the shared [PlaybackHandle]: the newest installed owner
 * wins, and stale owners can neither overwrite nor clear its state.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackHandleOwnershipTest {

    private lateinit var stack: TestStack

    @Before
    fun setUp() {
        stack = TestStack()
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

    private fun actions(tag: String) = PlaybackHandle.Actions(
        play = { tag },
        pause = { tag },
        next = { tag },
        previous = { tag },
    )

    @Test
    fun `a player installs the handle and clearing it releases every field`() {
        val viewModel = playerViewModel()
        assertNotNull(PlaybackHandle.actions)

        viewModel.callOnClearedForTest()

        assertNull(PlaybackHandle.actions)
        assertFalse(PlaybackHandle.playing.value)
        assertNull(PlaybackHandle.nowPlaying.value)
        assertEquals(0L, PlaybackHandle.positionMs())
    }

    @Test
    fun `a stale player cannot clear the newer players handle`() {
        val first = playerViewModel()
        val second = playerViewModel()
        val activeActions = PlaybackHandle.actions
        assertNotNull(activeActions)

        first.callOnClearedForTest()

        assertSame(activeActions, PlaybackHandle.actions)

        second.callOnClearedForTest()
        assertNull(PlaybackHandle.actions)
    }

    @Test
    fun `a second install wins and a stale owner cannot overwrite or release it`() {
        val firstNow = NowPlaying(1, "Old", "http://127.0.0.1/1.ts", StreamKind.LIVE)
        val secondNow = NowPlaying(2, "New", "http://127.0.0.1/2.ts", StreamKind.SERIES)

        val first = PlaybackHandle.install(actions("first")) { 111L }
        first.setPlaying(true)
        first.setNowPlaying(firstNow)
        assertTrue(first.isActive)

        val second = PlaybackHandle.install(actions("second")) { 222L }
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
        val owner = PlaybackHandle.install(actions("main")) { 42L }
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
