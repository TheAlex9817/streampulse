package com.iptvplayer.core.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.iptvplayer.core.R
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.RecordingStatus
import com.iptvplayer.core.data.model.ScheduledRecording
import com.iptvplayer.core.data.recording.RecordingOutcome
import com.iptvplayer.core.data.recording.RecordingPlan
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.di.PlaybackClient
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.cancellation.CancellationException

/**
 * Records one programmed window: it wakes at [ScheduledRecording.startUtc],
 * captures the channel until the window ends, stores the file where the user
 * chose and leaves the status that really happened (completed, interrupted or
 * missed). A recurrent row is replaced by the next occurrence.
 *
 * It runs as a long-running worker with a foreground notification, because a
 * recording outlives the 10-minute limit of an ordinary worker.
 */
@HiltWorker
class ScheduledRecordingWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val db: AppDatabase,
    private val catalog: CatalogRepository,
    private val settings: SettingsRepository,
    private val scheduler: RecordingScheduler,
    @param:PlaybackClient private val client: OkHttpClient,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getLong(KEY_ID, -1L)
        if (id <= 0L) return Result.success()
        val dao = db.scheduledRecordingDao()
        val row = dao.byId(id) ?: return Result.success()
        if (row.status != RecordingStatus.PENDING) return Result.success()

        val now = System.currentTimeMillis()
        when (RecordingPlan.outcome(now, row.startUtc, row.endUtc)) {
            RecordingOutcome.MISSED -> {
                dao.setStatus(id, RecordingStatus.MISSED)
                scheduleNext(row)
                return Result.success()
            }
            // Woke before the window: let WorkManager back off and retry.
            RecordingOutcome.WAITING -> return Result.retry()
            RecordingOutcome.START -> Unit
        }

        val stream = row.streamId?.let { catalog.channel(it) }
        if (stream == null) {
            dao.setStatus(id, RecordingStatus.MISSED)
            scheduleNext(row)
            return Result.success()
        }

        val foreground = runCatching { setForeground(foregroundInfo(row)) }
        if (foreground.isFailure) {
            // The system refused the foreground service: the capture cannot
            // run, and the row must not stay PENDING forever.
            dao.setStatus(id, RecordingStatus.INTERRUPTED)
            scheduleNext(row)
            return Result.failure()
        }
        dao.setStatus(id, RecordingStatus.RECORDING)

        val directory = recordingDirectory(applicationContext, settings.settings.first().recordingStorage)
        val file = uniqueFile(File(directory, RecordingPlan.fileName(row.channelName, row.startUtc)))
        val temp = File(directory, "${file.name}.part")
        val capture = withContext(Dispatchers.IO) { capture(stream.streamUrl, temp, row.endUtc) }
        // Moving the capture into place is part of the result, not a detail.
        val stored = capture.bytes > 0L && temp.renameTo(file)

        val status = when {
            capture.bytes <= 0L -> {
                temp.delete()
                RecordingStatus.INTERRUPTED
            }
            !stored -> {
                // The rename failed: there is no file to point the list at.
                temp.delete()
                RecordingStatus.INTERRUPTED
            }
            capture.completed -> RecordingStatus.COMPLETED
            // Stopped early but something was captured: keep it, flagged.
            else -> RecordingStatus.INTERRUPTED
        }
        dao.setStatus(id, status, if (stored && capture.bytes > 0L) file.absolutePath else null)
        scheduleNext(row)
        return Result.success()
    }

    /**
     * Copies the stream until the window closes or it ends.
     *
     * A blocking read only unblocks when the call is cancelled, so [onStopped]
     * cancels it; anything captured before that is still a valid file.
     */
    private suspend fun capture(url: String, temp: File, endUtc: Long): Capture {
        val request = Request.Builder().url(url).get().build()
        val call = client.newCall(request)
        // WorkManager stops a worker by cancelling its coroutine; a blocking
        // read only unblocks when the call is cancelled, so tie the two.
        val job = currentCoroutineContext()[Job]
        val onCancel = job?.invokeOnCompletion { call.cancel() }
        return try {
            call.execute().use { response ->
                val body = if (response.isSuccessful) response.body else null
                if (body == null) return Capture(0L, completed = false)
                var total = 0L
                var completed = false
                FileOutputStream(temp).use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (job?.isActive != false && System.currentTimeMillis() < endUtc) {
                            val read = input.read(buffer)
                            if (read < 0) {
                                // The stream ended. That is only "completed" if
                                // the window had already closed.
                                completed = RecordingPlan.reachedWindowEnd(
                                    System.currentTimeMillis(),
                                    endUtc,
                                )
                                break
                            }
                            out.write(buffer, 0, read)
                            total += read
                        }
                        // The window closed while the stream was still alive.
                        if (job?.isActive != false && System.currentTimeMillis() >= endUtc) completed = true
                    }
                }
                Capture(total, completed)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Capture(temp.length(), completed = false)
        } finally {
            onCancel?.dispose()
        }
    }

    private suspend fun scheduleNext(row: ScheduledRecording) {
        val next = RecordingPlan.nextFuture(
            startUtc = row.startUtc,
            endUtc = row.endUtc,
            recurrence = row.recurrence,
            nowUtc = System.currentTimeMillis(),
        ) ?: return
        val dao = db.scheduledRecordingDao()
        val id = dao.insert(
            row.copy(
                id = 0,
                startUtc = next.first,
                endUtc = next.second,
                status = RecordingStatus.PENDING,
                filePath = null,
                createdAt = System.currentTimeMillis(),
            ),
        )
        dao.byId(id)?.let(scheduler::enqueue)
    }

    private fun uniqueFile(file: File): File {
        if (!file.exists()) return file
        val base = file.nameWithoutExtension
        val extension = file.extension
        var index = 1
        while (true) {
            val candidate = File(file.parentFile, "$base-$index.$extension")
            if (!candidate.exists()) return candidate
            index++
        }
    }

    private fun foregroundInfo(row: ScheduledRecording): ForegroundInfo {
        val manager =
            applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    applicationContext.getString(R.string.recording_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(applicationContext.getString(R.string.recording_running))
            .setContentText(row.channelName)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        val id = row.id.toInt().coerceAtLeast(1)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(id, notification)
        }
    }

    private data class Capture(val bytes: Long, val completed: Boolean)

    companion object {
        const val KEY_ID = "scheduled_recording_id"
        private const val CHANNEL_ID = "recordings"
    }
}
