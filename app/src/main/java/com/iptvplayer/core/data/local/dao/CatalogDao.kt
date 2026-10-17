package com.iptvplayer.core.data.local.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import kotlinx.coroutines.flow.Flow

@Dao
interface CatalogDao {

    // ---------------------------------------------------------------- categories

    @Query(
        """
        SELECT * FROM categories
        WHERE kind = :kind AND (:playlistId IS NULL OR playlistId = :playlistId)
        ORDER BY sortIndex ASC, name COLLATE NOCASE ASC
        """,
    )
    fun observeCategories(kind: StreamKind, playlistId: Long?): Flow<List<Category>>

    @Query(
        """
        SELECT * FROM categories
        WHERE playlistId = :playlistId AND kind = :kind AND name = :name
        LIMIT 1
        """,
    )
    suspend fun findCategory(playlistId: Long, kind: StreamKind, name: String): Category?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCategory(category: Category): Long

    @Query(
        """
        DELETE FROM categories
        WHERE playlistId = :playlistId
          AND id NOT IN (
            SELECT categoryId FROM streams
            WHERE playlistId = :playlistId AND categoryId IS NOT NULL
          )
        """,
    )
    suspend fun deleteEmptyCategories(playlistId: Long)

    // ------------------------------------------------------------------- streams

    @Query(
        """
        SELECT * FROM streams
        WHERE kind = :kind
          AND (:playlistId IS NULL OR playlistId = :playlistId)
          AND (:categoryId IS NULL OR categoryId = :categoryId)
          AND (:query = '' OR name LIKE '%' || :query || '%')
        ORDER BY sortIndex ASC
        """,
    )
    fun pagingSource(
        kind: StreamKind,
        playlistId: Long?,
        categoryId: Long?,
        query: String,
    ): PagingSource<Int, Stream>

    @Query(
        """
        SELECT COUNT(*) FROM streams
        WHERE kind = :kind
          AND (:playlistId IS NULL OR playlistId = :playlistId)
          AND (:categoryId IS NULL OR categoryId = :categoryId)
          AND (:query = '' OR name LIKE '%' || :query || '%')
        """,
    )
    suspend fun countStreams(
        kind: StreamKind,
        playlistId: Long?,
        categoryId: Long?,
        query: String,
    ): Int

    @Query("SELECT * FROM streams WHERE id = :id")
    suspend fun streamById(id: Long): Stream?

    @Query("SELECT * FROM streams WHERE playlistId = :playlistId AND uid = :uid LIMIT 1")
    suspend fun streamByUid(playlistId: Long, uid: String): Stream?

    @Query("SELECT COUNT(*) FROM streams WHERE playlistId = :playlistId AND kind = :kind")
    suspend fun countByKind(playlistId: Long, kind: StreamKind): Int

    @Query("SELECT * FROM streams WHERE kind = :kind AND playlistId = :playlistId ORDER BY sortIndex ASC")
    suspend fun streamsOfPlaylist(playlistId: Long, kind: StreamKind): List<Stream>

    /**
     * Channel zapping follows the same order the user sees in the list, so
     * previous/next are plain neighbour lookups on [Stream.sortIndex].
     */
    @Query(
        """
        SELECT * FROM streams
        WHERE kind = :kind
          AND (:playlistId IS NULL OR playlistId = :playlistId)
          AND (:categoryId IS NULL OR categoryId = :categoryId)
          AND sortIndex < :sortIndex
        ORDER BY sortIndex DESC
        LIMIT 1
        """,
    )
    suspend fun previousStream(
        kind: StreamKind,
        playlistId: Long?,
        categoryId: Long?,
        sortIndex: Int,
    ): Stream?

    @Query(
        """
        SELECT * FROM streams
        WHERE kind = :kind
          AND (:playlistId IS NULL OR playlistId = :playlistId)
          AND (:categoryId IS NULL OR categoryId = :categoryId)
          AND sortIndex > :sortIndex
        ORDER BY sortIndex ASC
        LIMIT 1
        """,
    )
    suspend fun nextStream(
        kind: StreamKind,
        playlistId: Long?,
        categoryId: Long?,
        sortIndex: Int,
    ): Stream?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStreams(streams: List<Stream>)

    @Query("DELETE FROM streams WHERE playlistId = :playlistId AND kind = :kind")
    suspend fun deleteStreamsOfKind(playlistId: Long, kind: StreamKind)

    @Query("DELETE FROM streams WHERE playlistId = :playlistId")
    suspend fun deleteStreamsOfPlaylist(playlistId: Long)
}
