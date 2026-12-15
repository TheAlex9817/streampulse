package com.iptvplayer.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.iptvplayer.core.data.model.Favourite
import com.iptvplayer.core.data.model.StreamKind
import kotlinx.coroutines.flow.Flow

@Dao
interface FavouriteDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(favourite: Favourite): Long

    @Query("DELETE FROM favourites WHERE playlistId = :playlistId AND uid = :uid")
    suspend fun delete(playlistId: Long, uid: String)

    @Query("DELETE FROM favourites WHERE playlistId = :playlistId AND uid = :uid AND kind = :kind")
    suspend fun delete(playlistId: Long, uid: String, kind: StreamKind)

    @Query("SELECT uid FROM favourites WHERE playlistId = :playlistId AND kind = :kind")
    fun observeUids(playlistId: Long, kind: StreamKind): Flow<List<String>>

    // The browser shows every playlist, so favourites must be looked up by
    // kind alone: the playlist-scoped query would render stars empty there.
    // The uid is only unique inside a playlist, so the playlist id travels
    // with it.
    @Query("SELECT * FROM favourites WHERE kind = :kind")
    fun observeAll(kind: StreamKind): Flow<List<Favourite>>

    @Query("SELECT COUNT(*) FROM favourites WHERE playlistId = :playlistId AND uid = :uid")
    suspend fun isFavourite(playlistId: Long, uid: String): Boolean

    @Query("SELECT COUNT(*) FROM favourites WHERE playlistId = :playlistId AND uid = :uid AND kind = :kind")
    suspend fun isFavourite(playlistId: Long, uid: String, kind: StreamKind): Boolean

    /** Every favourite row, for the backup export (one query instead of one per playlist and kind). */
    @Query("SELECT * FROM favourites")
    suspend fun all(): List<Favourite>

}
