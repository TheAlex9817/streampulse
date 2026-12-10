package com.iptvplayer.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.iptvplayer.core.data.model.StreamStats
import kotlinx.coroutines.flow.Flow

@Dao
interface StreamStatsDao {

    @Query("SELECT * FROM stream_stats")
    fun observeAll(): Flow<List<StreamStats>>

    @Query("SELECT * FROM stream_stats WHERE streamId = :streamId")
    suspend fun byId(streamId: Long): StreamStats?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(stats: StreamStats)

    @Query("DELETE FROM stream_stats WHERE streamId = :streamId")
    suspend fun delete(streamId: Long)
}
