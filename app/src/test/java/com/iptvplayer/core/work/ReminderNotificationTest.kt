package com.iptvplayer.core.work

import android.app.Notification
import com.iptvplayer.core.data.model.Reminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * The notification a reminder fires, without WorkManager: what the viewer sees
 * and where tapping it lands.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReminderNotificationTest {

    private val context = RuntimeEnvironment.getApplication()

    private fun reminder(streamId: Long) = Reminder(
        id = 7,
        playlistId = 1,
        uid = "rem:7",
        xmltvChannelId = "one.news",
        title = "Racing vs Deportivo",
        streamId = streamId,
        startUtc = 1_000,
        fireAt = 2_000,
    )

    @Test
    fun `a reminder with a channel carries the deep link and the watch action`() {
        val notification = reminderNotification(context, reminder(streamId = 42))

        assertEquals(ReminderWorker.CHANNEL_ID, notification.channelId)
        assertEquals("Racing vs Deportivo", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(1, notification.actions.size)
        assertEquals("Watch", notification.actions.first().title.toString())
        val intent = Shadows.shadowOf(notification.contentIntent).savedIntent
        assertEquals("iptvplayer://play/42", intent.dataString)
    }

    @Test
    fun `a reminder without a channel opens the app and offers no action`() {
        val notification = reminderNotification(context, reminder(streamId = 0))

        // The platform leaves the array null when there is no action at all.
        assertEquals(0, notification.actions?.size ?: 0)
        val intent = Shadows.shadowOf(notification.contentIntent).savedIntent
        assertNull(intent.data)
        assertEquals("com.iptvplayer.MainActivity", intent.component?.className)
    }
}
