package com.iptvplayer.core.data.repo

import com.iptvplayer.core.data.importer.EpgImporter
import com.iptvplayer.core.data.importer.EpgSyncResult
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.common.EpgOffset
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
        val offset = stream.epgOffsetMinutes
        val providerNow = EpgOffset.providerNow(System.currentTimeMillis(), offset)
        val upcoming = db.epgDao().upcoming(stream.playlistId, key, providerNow, limit = 3)
        val now = upcoming.firstOrNull { it.startUtc <= providerNow }?.let { EpgOffset.shift(it, offset) }
        val next = upcoming.firstOrNull { it.startUtc > providerNow }?.let { EpgOffset.shift(it, offset) }
        return now to next
    }

    suspend fun upcoming(stream: Stream, limit: Int = 4): List<EpgProgram> {
        val key = stream.epgKey ?: return emptyList()
        val offset = stream.epgOffsetMinutes
        val providerNow = EpgOffset.providerNow(System.currentTimeMillis(), offset)
        return EpgOffset.shift(db.epgDao().upcoming(stream.playlistId, key, providerNow, limit), offset)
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

    /**
     * Emits whenever "now playing" can change.
     *
     * Instead of a fixed clock it sleeps until the next programme boundary
     * (the earliest `endUtc` still ahead), so an idle guide costs one cheap
     * indexed query per boundary instead of a full re-query every 30 s. Room
     * invalidations already cover data changes (imports, edits); this ticker
     * only covers time passing.
     */
    private val ticker: Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            val now = System.currentTimeMillis()
            val nextBoundary = runCatching { db.epgDao().nextBoundary(now) }.getOrNull()
            val wait = ((nextBoundary ?: (now + MAX_SLEEP_MS)) - now).coerceIn(MIN_SLEEP_MS, MAX_SLEEP_MS)
            delay(wait)
        }
    }

    private companion object {
        /** Never spin: a boundary already in the past waits at least a second. */
        const val MIN_SLEEP_MS = 1_000L
        /** Re-check at least this often, so a stale boundary cannot stall the label. */
        const val MAX_SLEEP_MS = 30_000L
    }
}
