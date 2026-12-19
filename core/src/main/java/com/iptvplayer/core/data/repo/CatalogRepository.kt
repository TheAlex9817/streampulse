package com.iptvplayer.core.data.repo

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.common.SdHdFold
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.EpgOverride
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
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
            .map { categories ->
                // The user's own preferences win over what the provider shipped.
                categories
                    .filter { !it.hidden }
                    .map { category ->
                        if (category.customName.isNullOrBlank()) category
                        else category.copy(name = category.customName)
                    }
            }

    /** Unfiltered categories, for the management screen (it must show hidden ones). */
    fun allCategories(kind: StreamKind, playlistId: Long?): Flow<List<Category>> =
        db.catalogDao().observeCategories(kind, playlistId)

    fun channels(
        kind: StreamKind = StreamKind.LIVE,
        playlistId: Long? = null,
        categoryId: Long? = null,
        query: String = "",
        favouritesOnly: Boolean = false,
        tag: String? = null,
        radioOnly: Boolean = false,
        sortByQuality: Boolean = false,
        hideLocked: Boolean = false,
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
                tag = tag,
                radioOnly = radioOnly,
                query = query.trim(),
                qualitySort = sortByQuality,
                hideLocked = hideLocked,
            )
        } else {
            db.catalogDao().pagingSource(
                kind = kind,
                playlistId = playlistId,
                categoryId = categoryId,
                tag = tag,
                radioOnly = radioOnly,
                query = query.trim(),
                qualitySort = sortByQuality,
                hideLocked = hideLocked,
            )
        }
    }.flow

    suspend fun count(
        kind: StreamKind = StreamKind.LIVE,
        playlistId: Long? = null,
        categoryId: Long? = null,
        query: String = "",
        favouritesOnly: Boolean = false,
        tag: String? = null,
        radioOnly: Boolean = false,
        hideLocked: Boolean = false,
    ): Int = if (favouritesOnly) {
        db.catalogDao().countStreamsFavourites(
            kind, playlistId, categoryId, tag, radioOnly, query.trim(), hideLocked,
        )
    } else {
        db.catalogDao().countStreams(
            kind, playlistId, categoryId, tag, radioOnly, query.trim(), hideLocked,
        )
    }

    fun observeTags(): Flow<List<String>> = db.catalogDao().observeTags()

    /**
     * Emits whenever the catalogue rows the Live home reads change: channel
     * edits (hide, rename, guide mapping), channel removals and playlist
     * changes, whoever wrote them.
     *
     * A table invalidation, not a query: no scan runs per emission, and writes
     * to the guide tables stay out of it, so an EPG tick does not reload the
     * home's channels.
     */
    fun catalogueChanges(): Flow<Unit> =
        db.invalidationTracker.createFlow("streams", "playlists").map { }

    /** User-owned channel fields: hidden, rename, manual number and tag. */
    suspend fun setStreamPreferences(
        stream: Stream,
        hidden: Boolean = stream.hidden,
        customName: String? = stream.customName,
        manualNumber: Int? = stream.manualNumber,
        tag: String? = stream.tag,
        epgOffsetMinutes: Int = stream.epgOffsetMinutes,
        audioLanguage: String? = stream.audioLanguage,
        subtitleLanguage: String? = stream.subtitleLanguage,
        showOnTvHome: Boolean = stream.showOnTvHome,
        forceSoftwareDecoder: Boolean = stream.forceSoftwareDecoder,
        subtitleUri: String? = stream.subtitleUri,
    ) = db.catalogDao().updateStreamPreferences(
        id = stream.id,
        hidden = hidden,
        customName = customName,
        manualNumber = manualNumber,
        tag = tag,
        epgOffsetMinutes = epgOffsetMinutes,
        audioLanguage = audioLanguage,
        subtitleLanguage = subtitleLanguage,
        showOnTvHome = showOnTvHome,
        forceSoftwareDecoder = forceSoftwareDecoder,
        subtitleUri = subtitleUri,
    )

    /** Channels the user pinned to the Android TV home row. */
    suspend fun channelsForTvHome(): List<Stream> = db.catalogDao().streamsForTvHome()

    /** Every stream of a kind, for bulk user actions (logo packs, SD folding). */
    suspend fun streamsOfKind(kind: StreamKind): List<Stream> = db.catalogDao().streamsOfKind(kind)

    suspend fun setCustomLogoPath(ids: List<Long>, path: String) {
        ids.chunked(400).forEach { db.catalogDao().setCustomLogoPath(it, path) }
    }

    /** Drops every pack logo, so a re-import never leaves a path to a deleted file. */
    suspend fun clearCustomLogoPaths() = db.catalogDao().clearCustomLogoPaths()

    suspend fun setCategoryPreferences(
        category: Category,
        hidden: Boolean = category.hidden,
        customName: String? = category.customName,
        locked: Boolean = category.locked,
    ) = db.catalogDao().updateCategoryPreferences(category.id, hidden, customName, locked)

    suspend fun setCategoryLocked(id: Long, locked: Boolean) =
        db.catalogDao().setCategoryLocked(id, locked)

    suspend fun setCategorySortIndex(id: Long, sortIndex: Int) =
        db.catalogDao().setCategorySortIndex(id, sortIndex)

    /**
     * Hides the SD twin of every HD channel. Explicit user action: it rewrites
     * the hidden flag, so it is never run automatically on an import.
     */
    suspend fun foldSdHdDuplicates(kind: StreamKind = StreamKind.LIVE): Int {
        val ids = SdHdFold.idsToHide(db.catalogDao().streamsOfKind(kind))
        ids.chunked(400).forEach { db.catalogDao().hideStreams(it) }
        return ids.size
    }

    suspend fun channel(id: Long): Stream? = db.catalogDao().streamById(id)

    /** The local row whose URL another device sent us, if this device has it. */
    suspend fun channelByUrl(url: String): Stream? = db.catalogDao().streamByUrl(url)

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
     * Previous and next channel in the same provider order the list shows, used
     * for channel zapping.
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
            providerOrder = stream.providerOrder,
        )
        val next = db.catalogDao().nextStream(
            kind = stream.kind,
            playlistId = playlistId,
            categoryId = categoryId,
            providerOrder = stream.providerOrder,
        )
        return previous to next
    }

    private companion object {
        const val PAGE_SIZE = 60
    }
}
