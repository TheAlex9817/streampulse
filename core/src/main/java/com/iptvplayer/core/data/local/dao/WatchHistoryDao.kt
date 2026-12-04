package com.iptvplayer.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.iptvplayer.core.data.model.WatchHistory
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchHistoryDao {

    @Query("SELECT * FROM watch_history ORDER BY updatedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<WatchHistory>>

    @Query("SELECT * FROM watch_history WHERE key = :key LIMIT 1")
    suspend fun byKey(key: String): WatchHistory?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: WatchHistory)

    @Query("DELETE FROM watch_history WHERE key = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM watch_history")
    suspend fun clear()
}
