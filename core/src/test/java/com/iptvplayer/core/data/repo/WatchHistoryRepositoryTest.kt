package com.iptvplayer.core.data.repo

import com.iptvplayer.core.data.local.dao.WatchHistoryDao
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.model.WatchHistory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Resume-point policy, exercised against a tiny in-memory DAO: no Room, no
 * device. What matters is which rows survive a [WatchHistoryRepository.save]
 * and which position the player gets back on resume.
 */
class WatchHistoryRepositoryTest {

    private val dao = FakeWatchHistoryDao()
    private val activeProfile = object : ActiveProfileProvider {
        override fun profile(): Flow<Long> = flowOf(1L)
        override suspend fun profileId(): Long = 1L
    }
    private val repo = WatchHistoryRepository(dao, activeProfile)

    @Test
    fun `save keeps a mid movie position`() = runTest {
        repo.save(history(position = 600_000, duration = 3_600_000))

        assertEquals(600_000L, dao.byKey(1L, "stream:1")?.positionMs)
    }

    @Test
    fun `save drops a position that is within the finish margin`() = runTest {
        repo.save(history(position = 3_595_000, duration = 3_600_000))

        assertNull(dao.byKey(1L, "stream:1"))
    }

    @Test
    fun `save ignores a position below the resume threshold`() = runTest {
        repo.save(history(position = 1_000, duration = 3_600_000))

        assertNull(dao.byKey(1L, "stream:1"))
    }

    @Test
    fun `save keeps a resume point for a short clip watched a few seconds`() = runTest {
        // 6s of a 20s clip: the old "duration - 30s" rule wrongly treated it as
        // finished and deleted the row.
        repo.save(history(position = 6_000, duration = 20_000))

        assertEquals(6_000L, dao.byKey(1L, "stream:1")?.positionMs)
    }

    @Test
    fun `save updates the existing row instead of duplicating it`() = runTest {
        repo.save(history(position = 10_000, duration = 3_600_000))
        val firstId = dao.byKey(1L, "stream:1")?.id
        repo.save(history(position = 20_000, duration = 3_600_000))

        assertEquals(firstId, dao.byKey(1L, "stream:1")?.id)
        assertEquals(20_000L, dao.byKey(1L, "stream:1")?.positionMs)
    }

    @Test
    fun `position returns the stored resume point`() = runTest {
        repo.save(history(position = 120_000, duration = 3_600_000))

        assertEquals(120_000L, repo.position("stream:1"))
    }

    @Test
    fun `position returns zero when there is nothing to resume`() = runTest {
        assertEquals(0L, repo.position("stream:missing"))
    }

    @Test
    fun `a position exactly at the resume threshold is still returned`() = runTest {
        // save() accepts exactly the threshold (it only rejects below it), so
        // position() must not reject it back.
        repo.save(history(position = 5_000, duration = 3_600_000))

        assertEquals(5_000L, repo.position("stream:1"))
    }

    private fun history(position: Long, duration: Long) = WatchHistory(
        key = "stream:1",
        playlistId = 1,
        kind = StreamKind.MOVIE,
        title = "Movie",
        positionMs = position,
        durationMs = duration,
    )

    private class FakeWatchHistoryDao : WatchHistoryDao {
        private val rows = LinkedHashMap<String, WatchHistory>()
        private var nextId = 1L

        override fun observeRecent(profileId: Long, limit: Int): Flow<List<WatchHistory>> = flowOf(rows.values.toList())

        override suspend fun byKey(profileId: Long, key: String): WatchHistory? = rows[key]

        override suspend fun upsert(entry: WatchHistory) {
            val id = if (entry.id == 0L) nextId++ else entry.id
            rows[entry.key] = entry.copy(id = id)
        }

        override suspend fun delete(profileId: Long, key: String) {
            rows.remove(key)
        }

        override suspend fun clear() {
            rows.clear()
        }
    }
}
