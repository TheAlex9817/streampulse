package com.iptvplayer.core.playback

import android.content.Intent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * The background service is the bridge between the system media controls and
 * the player: the buttons have to reach the ViewModel, and a title has to become
 * a media notification.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackServiceTest {

    private lateinit var service: PlaybackService
    private val calls = ArrayList<String>()

    @Before
    fun setUp() {
        PlaybackHandle.playing.value = false
        PlaybackHandle.actions = PlaybackHandle.Actions(
            play = { calls += "play" },
            pause = { calls += "pause" },
            next = { calls += "next" },
            previous = { calls += "previous" },
        )
        service = Robolectric.buildService(PlaybackService::class.java).create().get()
    }

    @After
    fun tearDown() {
        service.onDestroy()
        PlaybackHandle.actions = null
        PlaybackHandle.playing.value = false
    }

    private fun command(action: String) = service.onStartCommand(Intent(action), 0, 1)

    @Test
    fun `the transport buttons reach the player`() {
        command(PlaybackService.ACTION_PREVIOUS)
        command(PlaybackService.ACTION_NEXT)
        assertEquals(listOf("previous", "next"), calls)
    }

    @Test
    fun `toggle pauses what plays and plays what is paused`() {
        PlaybackHandle.playing.value = true
        command(PlaybackService.ACTION_TOGGLE)
        PlaybackHandle.playing.value = false
        command(PlaybackService.ACTION_TOGGLE)
        assertEquals(listOf("pause", "play"), calls)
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
