package com.iptvplayer.feature.player

import androidx.lifecycle.SavedStateHandle
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.playback.NowPlaying
import com.iptvplayer.core.playback.PlaybackHandle
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.callOnClearedForTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Characterization of the process-global [PlaybackHandle] before M7 phase 4.
 *
 * The handle has no owner token today: installing a player publishes its
 * actions for the service, the media session and the remote, and clearing any
 * player releases whatever is installed. The second test pins the
 * last-writer-wins bug the session controller has to remove.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackHandleOwnershipTest {

    private lateinit var stack: TestStack

    @Before
    fun setUp() {
        stack = TestStack()
        PlaybackHandle.actions = null
        PlaybackHandle.playing.value = false
        PlaybackHandle.nowPlaying.value = null
        PlaybackHandle.positionMs = { 0L }
    }

    @After
    fun tearDown() {
        PlaybackHandle.actions = null
        PlaybackHandle.playing.value = false
        PlaybackHandle.nowPlaying.value = null
        PlaybackHandle.positionMs = { 0L }
        stack.close()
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

    @Test
    fun `a player installs the handle and clearing it releases every field`() {
        val viewModel = playerViewModel()
        assertNotNull(PlaybackHandle.actions)

        PlaybackHandle.playing.value = true
        PlaybackHandle.nowPlaying.value =
            NowPlaying(7, "News", "http://127.0.0.1/7.ts", StreamKind.LIVE)

        viewModel.callOnClearedForTest()

        assertNull(PlaybackHandle.actions)
        assertFalse(PlaybackHandle.playing.value)
        assertNull(PlaybackHandle.nowPlaying.value)
        assertEquals(0L, PlaybackHandle.positionMs())
    }

    @Test
    fun `a stale player clears the handle installed by a newer one`() {
        val first = playerViewModel()
        val second = playerViewModel()
        assertNotNull(PlaybackHandle.actions)

        // Current behaviour: the handle has no owner, so the first ViewModel's
        // onCleared blanks the session the second one just installed.
        first.callOnClearedForTest()
        assertNull(PlaybackHandle.actions)

        second.callOnClearedForTest()
    }
}
