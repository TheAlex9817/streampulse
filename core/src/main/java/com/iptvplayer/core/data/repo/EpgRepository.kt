package com.iptvplayer.core.data.repo

import com.iptvplayer.core.data.importer.EpgImporter
import com.iptvplayer.core.data.importer.EpgSyncResult
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.EpgSearchResult
import com.iptvplayer.core.data.model.Stream
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class EpgRepository @Inject constructor(
    private val db: AppDatabase,
    private val importer: EpgImporter,
) {

    /**
     * "On air right now" for every live channel, keyed with [EpgProgram.mapKey].
     *
     * One row per channel, so the whole map can be kept in memory and each row of
     * a 20k-channel list can show its current programme without extra queries.
     * Re-querying happens on the ticker and on any database change.
     */
    fun observeNowPlaying(): Flow<Map<String, EpgProgram>> =
        ticker.flatMapLatest { db.epgDao().observeNowPlaying(System.currentTimeMillis()) }
            .map { programs ->
                programs.associateBy { EpgProgram.mapKey(it.playlistId, it.xmltvChannelId) }
            }
            .distinctUntilChanged()

    /** Current and next programme for one channel, used by the player overlay. */
    suspend fun nowNext(stream: Stream): Pair<EpgProgram?, EpgProgram?> {
        val key = stream.epgKey ?: return null to null
        val upcoming = db.epgDao().upcoming(stream.playlistId, key, System.currentTimeMillis(), limit = 3)
        val now = upcoming.firstOrNull { it.startUtc <= System.currentTimeMillis() }
        val next = upcoming.firstOrNull { it.startUtc > System.currentTimeMillis() }
        return now to next
    }

    suspend fun upcoming(stream: Stream, limit: Int = 4): List<EpgProgram> {
        val key = stream.epgKey ?: return emptyList()
        return db.epgDao().upcoming(stream.playlistId, key, System.currentTimeMillis(), limit)
    }

    suspend fun programsInWindow(playlistId: Long, fromUtc: Long, toUtc: Long): List<EpgProgram> =
        db.epgDao().allProgramsInWindow(playlistId, fromUtc, toUtc)

    suspend fun search(query: String, limit: Int = 100): List<EpgSearchResult> {
        val clean = query.trim()
        if (clean.length < 2) return emptyList()
        return db.epgDao().searchPrograms(clean, System.currentTimeMillis(), limit)
    }

    suspend fun sync(playlistId: Long, urlOverride: String? = null): EpgSyncResult {
        val playlist = db.playlistDao().byId(playlistId)
            ?: throw IllegalArgumentException("Playlist not found")
        return importer.sync(playlist, urlOverride)
    }

    suspend fun hasGuide(playlistId: Long): Boolean =
        db.epgDao().epgChannelCount(playlistId, System.currentTimeMillis()) > 0

    /** Distinct XMLTV channel ids present in the imported guide of a playlist. */
    suspend fun availableChannels(playlistId: Long): List<String> =
        db.epgDao().distinctChannelIds(playlistId)

    /** The programme on air right now for one XMLTV channel id, if any. */
    suspend fun currentProgram(playlistId: Long, xmltvChannelId: String): EpgProgram? =
        db.epgDao().currentProgram(playlistId, xmltvChannelId, System.currentTimeMillis())

    private val ticker: Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(TICK_MS)
        }
    }

    private companion object {
        /** Programme boundaries only need second-level accuracy; 30s is plenty. */
        const val TICK_MS = 30_000L
    }
}
