package com.iptvplayer.core.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.iptvplayer.core.data.model.ScheduledRecording
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Turns a [ScheduledRecording] row into one WorkManager job, and back.
 *
 * The job is unique per row and is replaced when the row is edited, so a
 * cancelled or rescheduled recording never leaves a stale job behind.
 */
@Singleton
class RecordingScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {

    fun enqueue(recording: ScheduledRecording) {
        val delay = (recording.startUtc - System.currentTimeMillis()).coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<ScheduledRecordingWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .setInputData(workDataOf(ScheduledRecordingWorker.KEY_ID to recording.id))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            uniqueName(recording.id),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun cancel(id: Long) {
        WorkManager.getInstance(context).cancelUniqueWork(uniqueName(id))
    }

    private fun uniqueName(id: Long) = "$UNIQUE_PREFIX$id"

    private companion object {
        const val UNIQUE_PREFIX = "scheduled-recording-"
    }
}
