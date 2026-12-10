package com.iptvplayer.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.iptvplayer.core.data.model.StreamSource
import kotlinx.coroutines.flow.Flow

@Dao
interface StreamSourceDao {

    @Query("SELECT * FROM stream_sources WHERE streamId = :streamId ORDER BY position ASC")
    fun observe(streamId: Long): Flow<List<StreamSource>>

    @Query("SELECT * FROM stream_sources WHERE streamId = :streamId ORDER BY position ASC")
    suspend fun forStream(streamId: Long): List<StreamSource>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(source: StreamSource): Long

    @Query("DELETE FROM stream_sources WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM stream_sources WHERE streamId = :streamId")
    suspend fun nextPosition(streamId: Long): Int

    /** Appends at the end of the ladder, never overwriting an existing slot. */
    @Transaction
    suspend fun append(streamId: Long, url: String): Long =
        insert(StreamSource(streamId = streamId, url = url, position = nextPosition(streamId)))

    @Query("DELETE FROM stream_sources WHERE streamId = :streamId")
    suspend fun deleteForStream(streamId: Long)
}
