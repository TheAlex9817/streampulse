package com.iptvplayer.core.data.repo

import com.iptvplayer.core.data.local.dao.FavouriteDao
import com.iptvplayer.core.data.model.Favourite
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FavouriteRepository @Inject constructor(
    private val dao: FavouriteDao,
) {

    fun observeUids(playlistId: Long, kind: StreamKind): Flow<Set<String>> =
        dao.observeUids(playlistId, kind).map { it.toSet() }

    /**
     * Favourite keys of one playlist. The key carries the playlist id because
     * the uid alone is only unique inside a playlist.
     */
    fun observeKeys(playlistId: Long, kind: StreamKind): Flow<Set<String>> =
        dao.observeUids(playlistId, kind).map { uids -> uids.map { "$playlistId:$it" }.toSet() }

    /** Favourite keys of every playlist, for the browsers that show them all. */
    fun observeAllKeys(kind: StreamKind): Flow<Set<String>> =
        dao.observeAll(kind).map { rows -> rows.map { "${it.playlistId}:${it.uid}" }.toSet() }

    suspend fun isFavourite(playlistId: Long, uid: String): Boolean =
        dao.isFavourite(playlistId, uid)

    /** Every favourite row, for the backup export. */
    suspend fun all(): List<Favourite> = dao.all()

    suspend fun toggle(stream: Stream) {
        if (dao.isFavourite(stream.playlistId, stream.uid)) {
            dao.delete(stream.playlistId, stream.uid)
        } else {
            dao.insert(Favourite(playlistId = stream.playlistId, uid = stream.uid, kind = stream.kind))
        }
    }

    suspend fun deleteForPlaylist(playlistId: Long) = dao.deleteForPlaylist(playlistId)
}
