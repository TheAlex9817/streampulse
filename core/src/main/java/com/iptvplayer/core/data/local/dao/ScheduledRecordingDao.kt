package com.iptvplayer.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.iptvplayer.core.data.model.RecordingStatus
import com.iptvplayer.core.data.model.ScheduledRecording
import kotlinx.coroutines.flow.Flow

@Dao
interface ScheduledRecordingDao {

    @Query("SELECT * FROM scheduled_recordings ORDER BY startUtc ASC")
    fun observeAll(): Flow<List<ScheduledRecording>>

    @Query("SELECT * FROM scheduled_recordings WHERE id = :id")
    suspend fun byId(id: Long): ScheduledRecording?

    /** Idempotence guard: the same programme must not be queued twice. */
    @Query(
        """
        SELECT * FROM scheduled_recordings
        WHERE playlistId = :playlistId AND uid = :uid AND startUtc = :startUtc
          AND status = 'PENDING'
        LIMIT 1
        """,
    )
    suspend fun pendingFor(playlistId: Long, uid: String, startUtc: Long): ScheduledRecording?

    /** A worker killed mid-window leaves RECORDING behind: reconcile it later. */
    @Query(
        "UPDATE scheduled_recordings SET status = 'INTERRUPTED' " +
            "WHERE status = 'RECORDING' AND endUtc < :now",
    )
    suspend fun markStaleRecording(now: Long): Int

    /** Pending windows that already opened, for a wake-up catch-up after boot. */
    @Query("SELECT * FROM scheduled_recordings WHERE status = 'PENDING' AND startUtc <= :now ORDER BY startUtc ASC")
    suspend fun due(now: Long): List<ScheduledRecording>

    @Insert
    suspend fun insert(recording: ScheduledRecording): Long

    @Update
    suspend fun update(recording: ScheduledRecording)

    @Query("UPDATE scheduled_recordings SET status = :status, filePath = :filePath WHERE id = :id")
    suspend fun setStatus(id: Long, status: RecordingStatus, filePath: String? = null)

    @Query("DELETE FROM scheduled_recordings WHERE id = :id")
    suspend fun deleteById(id: Long)
}
