package com.iptvplayer.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.iptvplayer.core.data.model.EpgOverride

@Dao
interface EpgOverrideDao {

    @Query("SELECT * FROM epg_overrides WHERE playlistId = :playlistId")
    suspend fun byPlaylist(playlistId: Long): List<EpgOverride>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(override: EpgOverride)

    @Query("DELETE FROM epg_overrides WHERE playlistId = :playlistId AND uid = :uid")
    suspend fun delete(playlistId: Long, uid: String)

    @Query("DELETE FROM epg_overrides WHERE playlistId = :playlistId")
    suspend fun deleteForPlaylist(playlistId: Long)
}
