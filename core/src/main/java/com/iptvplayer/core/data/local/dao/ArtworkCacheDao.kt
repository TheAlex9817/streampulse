package com.iptvplayer.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.iptvplayer.core.data.model.ArtworkCache

@Dao
interface ArtworkCacheDao {

    @Query("SELECT * FROM artwork_cache WHERE playlistId = :playlistId AND uid IN (:uids)")
    suspend fun forUids(playlistId: Long, uids: List<String>): List<ArtworkCache>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: ArtworkCache)

    @Query("DELETE FROM artwork_cache WHERE playlistId = :playlistId")
    suspend fun deleteForPlaylist(playlistId: Long)
}
