package com.iptvplayer.core.data.repo

import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.RecordingRecurrence
import com.iptvplayer.core.data.model.ScheduledRecording
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.work.RecordingScheduler
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Programs recordings from the guide and keeps their WorkManager jobs in sync.
 *
 * A row is the source of truth; the job only wakes the app at the right time.
 * Recurrence is materialised as a new row per occurrence, so every capture has
 * its own status and file.
 */
@Singleton
class RecordingScheduleRepository @Inject constructor(
    private val db: AppDatabase,
    private val scheduler: RecordingScheduler,
) {

    fun observeAll(): Flow<List<ScheduledRecording>> = db.scheduledRecordingDao().observeAll()

    suspend fun schedule(
        stream: Stream,
        program: EpgProgram,
        recurrence: RecordingRecurrence = RecordingRecurrence.ONCE,
    ): Long {
        // The guide already toggles, but a double tap or two screens could
        // still queue the same programme twice.
        db.scheduledRecordingDao().pendingFor(stream.playlistId, stream.uid, program.startUtc)
            ?.let { return it.id }
        val id = db.scheduledRecordingDao().insert(
            ScheduledRecording(
                playlistId = stream.playlistId,
                uid = stream.uid,
                streamId = stream.id,
                channelName = stream.displayName,
                title = program.title,
                startUtc = program.startUtc,
                endUtc = program.endUtc,
                recurrence = recurrence,
            ),
        )
        db.scheduledRecordingDao().byId(id)?.let(scheduler::enqueue)
        return id
    }

    suspend fun cancel(id: Long) {
        scheduler.cancel(id)
        db.scheduledRecordingDao().deleteById(id)
    }

    /**
     * Re-enqueues windows that opened while the app was not running. WorkManager
     * restores its own jobs across reboots; this covers the ones that were due
     * before it could.
     */
    suspend fun reschedulePending(now: Long = System.currentTimeMillis()) {
        db.scheduledRecordingDao().markStaleRecording(now)
        db.scheduledRecordingDao().due(now).forEach(scheduler::enqueue)
    }
}
