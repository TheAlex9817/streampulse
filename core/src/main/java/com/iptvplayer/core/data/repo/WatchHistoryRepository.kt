package com.iptvplayer.core.data.repo

import com.iptvplayer.core.data.local.dao.WatchHistoryDao
import com.iptvplayer.core.data.model.WatchHistory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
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
    private val activeProfile: ActiveProfileProvider,
) {

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observeRecent(limit: Int = 20): Flow<List<WatchHistory>> =
        activeProfile.profile().flatMapLatest { dao.observeRecent(it, limit) }

    suspend fun position(key: String): Long =
        dao.byKey(activeProfile.profileId(), key)?.positionMs?.takeIf { it >= MIN_RESUME_MS } ?: 0L

    suspend fun save(entry: WatchHistory) {
        val profileId = activeProfile.profileId()
        if (entry.isFinished) {
            dao.delete(profileId, entry.key)
            return
        }
        if (entry.positionMs < MIN_RESUME_MS) return
        val existing = dao.byKey(profileId, entry.key)
        dao.upsert(entry.copy(profileId = profileId, id = existing?.id ?: 0))
    }

    suspend fun clear(key: String) = dao.delete(activeProfile.profileId(), key)

    suspend fun clearAll() = dao.clear()

    private companion object {
        const val MIN_RESUME_MS = 5_000L
    }
}
