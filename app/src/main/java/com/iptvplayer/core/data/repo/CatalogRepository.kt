package com.iptvplayer.core.data.repo

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.EpgOverride
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads the channel catalogue.
 *
 * Channel lists are paged straight from SQLite: subscriptions regularly carry
 * 20k+ channels and loading them into memory would stall a TV box.
 */
@Singleton
class CatalogRepository @Inject constructor(
    private val db: AppDatabase,
) {

    fun observeCategories(kind: StreamKind, playlistId: Long?): Flow<List<Category>> =
        db.catalogDao().observeCategories(kind, playlistId)

    fun channels(
        kind: StreamKind = StreamKind.LIVE,
        playlistId: Long? = null,
        categoryId: Long? = null,
        query: String = "",
        favouritesOnly: Boolean = false,
    ): Flow<PagingData<Stream>> = Pager(
        config = PagingConfig(
            pageSize = PAGE_SIZE,
            initialLoadSize = PAGE_SIZE * 2,
            prefetchDistance = PAGE_SIZE / 2,
            enablePlaceholders = false,
        ),
    ) {
        if (favouritesOnly) {
            db.catalogDao().pagingSourceFavourites(
                kind = kind,
                playlistId = playlistId,
                categoryId = categoryId,
                query = query.trim(),
            )
        } else {
            db.catalogDao().pagingSource(
                kind = kind,
                playlistId = playlistId,
                categoryId = categoryId,
                query = query.trim(),
            )
        }
    }.flow

    suspend fun count(
        kind: StreamKind = StreamKind.LIVE,
        playlistId: Long? = null,
        categoryId: Long? = null,
        query: String = "",
        favouritesOnly: Boolean = false,
    ): Int = if (favouritesOnly) {
        db.catalogDao().countStreamsFavourites(kind, playlistId, categoryId, query.trim())
    } else {
        db.catalogDao().countStreams(kind, playlistId, categoryId, query.trim())
    }

    suspend fun channel(id: Long): Stream? = db.catalogDao().streamById(id)

    suspend fun search(kind: StreamKind, query: String, limit: Int = 40): List<Stream> =
        db.catalogDao().searchStreams(kind, query.trim(), limit)

    suspend fun firstStreams(
        playlistId: Long,
        kind: StreamKind,
        categoryId: Long?,
        limit: Int,
    ): List<Stream> = db.catalogDao().firstStreams(playlistId, kind, categoryId, limit)

    /**
     * Binds a channel to an XMLTV id, or clears the binding.
     *
     * The binding is stored both on the row (so the list updates immediately)
     * and in `epg_overrides` (so a playlist refresh, which rewrites the row,
     * does not silently drop the viewer's manual mapping).
     */
    suspend fun setEpgKey(streamId: Long, epgKey: String?) {
        val stream = db.catalogDao().streamById(streamId) ?: return
        db.catalogDao().setEpgKey(streamId, epgKey)
        if (epgKey.isNullOrBlank()) {
            db.epgOverrideDao().delete(stream.playlistId, stream.uid)
        } else {
            db.epgOverrideDao().upsert(
                EpgOverride(
                    playlistId = stream.playlistId,
                    uid = stream.uid,
                    epgKey = epgKey,
                ),
            )
        }
    }

    suspend fun channelsOf(playlistId: Long, kind: StreamKind = StreamKind.LIVE): List<Stream> =
        db.catalogDao().streamsOfPlaylist(playlistId, kind)

    /**
     * Previous and next channel in the same order the list shows, used for
     * channel zapping.
     */
    suspend fun neighbours(
        stream: Stream,
        playlistId: Long? = stream.playlistId,
        categoryId: Long? = null,
    ): Pair<Stream?, Stream?> {
        val previous = db.catalogDao().previousStream(
            kind = stream.kind,
            playlistId = playlistId,
            categoryId = categoryId,
            sortIndex = stream.sortIndex,
        )
        val next = db.catalogDao().nextStream(
            kind = stream.kind,
            playlistId = playlistId,
            categoryId = categoryId,
            sortIndex = stream.sortIndex,
        )
        return previous to next
    }

    private companion object {
        const val PAGE_SIZE = 60
    }
}
