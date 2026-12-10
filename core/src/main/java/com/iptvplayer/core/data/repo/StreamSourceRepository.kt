package com.iptvplayer.core.data.repo

import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.StreamSource
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

@Singleton
class StreamSourceRepository @Inject constructor(
    private val db: AppDatabase,
) {

    fun observe(streamId: Long): Flow<List<StreamSource>> = db.streamSourceDao().observe(streamId)

    suspend fun forStream(streamId: Long): List<StreamSource> = db.streamSourceDao().forStream(streamId)

    /** Appends an alternative URL; blanks and duplicates of the primary are ignored. */
    suspend fun add(streamId: Long, url: String, primaryUrl: String): Boolean {
        val clean = url.trim()
        if (clean.isEmpty() || clean == primaryUrl) return false
        if (forStream(streamId).any { it.url == clean }) return false
        return db.streamSourceDao().append(streamId, clean) > 0
    }

    suspend fun remove(id: Long) = db.streamSourceDao().delete(id)
}
