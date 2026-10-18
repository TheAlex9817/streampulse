package com.iptvplayer.core.data.repo

import com.iptvplayer.core.data.local.dao.ReminderDao
import com.iptvplayer.core.data.model.Reminder
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReminderRepository @Inject constructor(
    private val dao: ReminderDao,
) {

    fun observeAll(): Flow<List<Reminder>> = dao.observeAll()

    suspend fun add(reminder: Reminder): Long = dao.insert(reminder)

    suspend fun cancel(id: Long) = dao.delete(id)

    suspend fun cancelByKey(playlistId: Long, uid: String, xmltvChannelId: String, startUtc: Long) =
        dao.deleteByKey(playlistId, uid, xmltvChannelId, startUtc)

    suspend fun due(now: Long): List<Reminder> = dao.due(now)

    suspend fun markNotified(id: Long) = dao.markNotified(id)

    suspend fun deleteForPlaylist(playlistId: Long) = dao.deleteForPlaylist(playlistId)
}
