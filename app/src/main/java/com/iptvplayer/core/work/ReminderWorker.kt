package com.iptvplayer.core.work

import com.iptvplayer.core.common.bestEffort
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.iptvplayer.MainActivity
import com.iptvplayer.core.R
import com.iptvplayer.core.common.ReminderSwitch
import com.iptvplayer.core.data.repo.ReminderRepository
import com.iptvplayer.core.reminders.ReminderSwitcher
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * Posts notifications for reminders that are due.
 *
 * Runs periodically (every 15 minutes) so a reminder set on a programme that
 * airs in 2 hours still fires on time without keeping a long-lived alarm.
 */
@HiltWorker
class ReminderWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val reminders: ReminderRepository,
    private val switcher: ReminderSwitcher,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        // A denied permission means the notification would be silently
        // dropped; leave the reminder unnotified so a later run can retry it.
        if (!NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()) {
            return Result.success()
        }
        val now = System.currentTimeMillis()
        val due = reminders.due(now)
        for (reminder in due) {
            // A player that is already open takes the channel over; with no
            // player listening the same request is dropped and the
            // notification is the way in.
            if (ReminderSwitch.shouldSwitch(reminder.autoSwitch, reminder.streamId)) {
                switcher.request(reminder.streamId)
            }
            postNotification(applicationContext, reminder)
            reminders.markNotified(reminder.id)
        }
        return Result.success()
    }

    private fun postNotification(context: Context, reminder: com.iptvplayer.core.data.model.Reminder) {
        // From API 33 the notification is silently dropped unless the runtime
        // grant is there; asking the system first is what lint wants and what
        // keeps the worker from throwing into WorkManager.
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) {
            bestEffort {
                NotificationManagerCompat.from(context)
                    .notify(reminder.id.toInt(), reminderNotification(context, reminder))
            }
        }
    }

    private fun playUri(streamId: Long) = "iptvplayer://play/$streamId".toUri()

    companion object {
        const val CHANNEL_ID = "reminders"
        const val UNIQUE_NAME = "reminder-worker"

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ReminderWorker>(15, TimeUnit.MINUTES).build(),
            )
        }

        fun createChannel(context: Context) {
            run {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.reminder_channel_name),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = context.getString(R.string.reminder_channel_desc)
                }
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                    .createNotificationChannel(channel)
            }
        }
    }
}

/**
 * The notification of one reminder, built apart from posting it.
 *
 * The deep link is the one a TV home card uses: tapping opens the channel
 * straight in the player instead of dropping the viewer on the shell. Only a
 * reminder that knows its channel gets the action.
 */
internal fun reminderNotification(context: Context, reminder: com.iptvplayer.core.data.model.Reminder): android.app.Notification {
    val appContext = context.applicationContext
    val target = if (reminder.streamId > 0L) {
        Intent(
            Intent.ACTION_VIEW,
            "iptvplayer://play/${reminder.streamId}".toUri(),
            appContext,
            MainActivity::class.java,
        )
    } else {
        Intent(appContext, MainActivity::class.java)
    }.apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val pending = PendingIntent.getActivity(
        context,
        reminder.id.toInt(),
        target,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val builder = NotificationCompat.Builder(context, ReminderWorker.CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(reminder.title)
        .setContentText(context.getString(R.string.reminder_fires, reminder.title))
        .setStyle(NotificationCompat.BigTextStyle().bigText(reminder.title))
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setContentIntent(pending)
        .setAutoCancel(true)
    if (reminder.streamId > 0L) {
        builder.addAction(
            R.drawable.ic_notification,
            context.getString(R.string.reminder_watch),
            pending,
        )
    }
    return builder.build()
}
