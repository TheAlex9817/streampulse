package com.iptvplayer.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.iptvplayer.core.data.model.Playlist
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {

    @Query("SELECT * FROM playlists ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<Playlist>>

    @Query("SELECT * FROM playlists ORDER BY createdAt ASC")
    suspend fun all(): List<Playlist>

    @Query("SELECT * FROM playlists WHERE id = :id")
    fun observeById(id: Long): Flow<Playlist?>

    @Query("SELECT * FROM playlists WHERE id = :id")
    suspend fun byId(id: Long): Playlist?

    @Query("SELECT * FROM playlists WHERE enabled = 1 ORDER BY createdAt ASC")
    suspend fun enabled(): List<Playlist>

    @Query("SELECT * FROM playlists WHERE enabled = 1 AND autoRefresh = 1 ORDER BY createdAt ASC")
    suspend fun refreshable(): List<Playlist>

    @Query("SELECT COUNT(*) FROM playlists")
    suspend fun count(): Int

    @Insert
    suspend fun insert(playlist: Playlist): Long

    @Update
    suspend fun update(playlist: Playlist)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE playlists SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE playlists SET epgUrl = :epgUrl, epgUrls = :epgUrls WHERE id = :id")
    suspend fun setEpgUrls(id: Long, epgUrl: String?, epgUrls: String?)

    @Query(
        """
        UPDATE playlists
        SET lastRefreshedAt = :timestamp, lastError = :error,
            liveCount = :live, movieCount = :movies, seriesCount = :series
        WHERE id = :id
        """,
    )
    suspend fun updateImportResult(
        id: Long,
        timestamp: Long,
        error: String?,
        live: Int,
        movies: Int,
        series: Int,
    )

    @Query("UPDATE playlists SET lastError = :error WHERE id = :id")
    suspend fun setImportError(id: Long, error: String?)

    @Query(
        """
        UPDATE playlists SET
            accountStatus = :status,
            accountExpiresAt = :expiresAt,
            accountMaxConnections = :maxConnections,
            accountActiveConnections = :activeConnections,
            accountTrial = :trial,
            accountCheckedAt = :checkedAt
        WHERE id = :id
        """,
    )
    suspend fun setAccountSnapshot(
        id: Long,
        status: String?,
        expiresAt: Long?,
        maxConnections: Int?,
        activeConnections: Int?,
        trial: Boolean,
        checkedAt: Long,
    )

    @Query("UPDATE playlists SET epgProgramCount = :count WHERE id = :id")
    suspend fun updateEpgCount(id: Long, count: Int)

    @Query("UPDATE playlists SET etag = :etag, lastModified = :lastModified WHERE id = :id")
    suspend fun updateValidators(id: Long, etag: String?, lastModified: String?)

    @Query("UPDATE playlists SET epgEtag = :etag, epgLastModified = :lastModified WHERE id = :id")
    suspend fun updateEpgValidators(id: Long, etag: String?, lastModified: String?)
}
