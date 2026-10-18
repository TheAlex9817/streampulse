package com.iptvplayer.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.iptvplayer.core.data.model.Reminder
import kotlinx.coroutines.flow.Flow

@Dao
interface ReminderDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(reminder: Reminder): Long

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM reminders WHERE playlistId = :playlistId AND uid = :uid AND xmltvChannelId = :xmltvChannelId AND startUtc = :startUtc")
    suspend fun deleteByKey(playlistId: Long, uid: String, xmltvChannelId: String, startUtc: Long)

    @Query("SELECT * FROM reminders ORDER BY fireAt ASC")
    fun observeAll(): Flow<List<Reminder>>

    @Query("SELECT * FROM reminders WHERE notified = 0 AND fireAt <= :now")
    suspend fun due(now: Long): List<Reminder>

    @Query("UPDATE reminders SET notified = 1 WHERE id = :id")
    suspend fun markNotified(id: Long)

    @Query("DELETE FROM reminders WHERE playlistId = :playlistId")
    suspend fun deleteForPlaylist(playlistId: Long)
}
