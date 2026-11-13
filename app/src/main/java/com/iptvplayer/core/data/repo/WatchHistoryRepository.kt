package com.iptvplayer.core.data.repo

import com.iptvplayer.core.data.local.dao.WatchHistoryDao
import com.iptvplayer.core.data.model.WatchHistory
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resume points for movies and episodes.
 *
 * A position below a few seconds is noise, and a position within the last
 * half-minute means the viewer finished: both are not worth a "continue
 * watching" entry, so the row is removed instead.
 */
@Singleton
class WatchHistoryRepository @Inject constructor(
    private val dao: WatchHistoryDao,
) {

    fun observeRecent(limit: Int = 20): Flow<List<WatchHistory>> = dao.observeRecent(limit)

    suspend fun position(key: String): Long =
        dao.byKey(key)?.positionMs?.takeIf { it > MIN_RESUME_MS } ?: 0L

    suspend fun save(entry: WatchHistory) {
        if (entry.durationMs > 0 && entry.positionMs >= entry.durationMs - FINISHED_MARGIN_MS) {
            dao.delete(entry.key)
            return
        }
        if (entry.positionMs < MIN_RESUME_MS) return
        val existing = dao.byKey(entry.key)
        dao.upsert(entry.copy(id = existing?.id ?: 0))
    }

    suspend fun clear(key: String) = dao.delete(key)

    suspend fun clearAll() = dao.clear()

    private companion object {
        const val MIN_RESUME_MS = 5_000L
        const val FINISHED_MARGIN_MS = 30_000L
    }
}
