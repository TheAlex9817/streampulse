package com.iptvplayer.core.data.local.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.Episode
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

    /**
     * The unfiltered catalogue.
     *
     * It deliberately does not touch the `favourites` table: Room invalidates a
     * paging source when any table it reads changes, and a favourite toggle
     * would then reload the whole list, dropping the focus the viewer had.
     */
    @Query(
        """
        SELECT * FROM streams s
        WHERE s.kind = :kind
          AND (:playlistId IS NULL OR s.playlistId = :playlistId)
          AND (:categoryId IS NULL OR s.categoryId = :categoryId)
          AND (:query = '' OR s.name LIKE '%' || :query || '%')
        ORDER BY s.sortIndex ASC
        """,
    )
    fun pagingSource(
        kind: StreamKind,
        playlistId: Long?,
        categoryId: Long?,
        query: String,
    ): PagingSource<Int, Stream>

    /** The favourites-only view: here a favourite write must refresh the list. */
    @Query(
        """
        SELECT * FROM streams s
        WHERE s.kind = :kind
          AND (:playlistId IS NULL OR s.playlistId = :playlistId)
          AND (:categoryId IS NULL OR s.categoryId = :categoryId)
          AND (:query = '' OR s.name LIKE '%' || :query || '%')
          AND EXISTS (
                SELECT 1 FROM favourites f
                WHERE f.playlistId = s.playlistId AND f.uid = s.uid AND f.kind = s.kind
          )
        ORDER BY s.sortIndex ASC
        """,
    )
    fun pagingSourceFavourites(
        kind: StreamKind,
        playlistId: Long?,
        categoryId: Long?,
        query: String,
    ): PagingSource<Int, Stream>

    @Query(
        """
        SELECT COUNT(*) FROM streams s
        WHERE s.kind = :kind
          AND (:playlistId IS NULL OR s.playlistId = :playlistId)
          AND (:categoryId IS NULL OR s.categoryId = :categoryId)
          AND (:query = '' OR s.name LIKE '%' || :query || '%')
        """,
    )
    suspend fun countStreams(
        kind: StreamKind,
        playlistId: Long?,
        categoryId: Long?,
        query: String,
    ): Int

    @Query(
        """
        SELECT COUNT(*) FROM streams s
        WHERE s.kind = :kind
          AND (:playlistId IS NULL OR s.playlistId = :playlistId)
          AND (:categoryId IS NULL OR s.categoryId = :categoryId)
          AND (:query = '' OR s.name LIKE '%' || :query || '%')
          AND EXISTS (
                SELECT 1 FROM favourites f
                WHERE f.playlistId = s.playlistId AND f.uid = s.uid AND f.kind = s.kind
          )
        """,
    )
    suspend fun countStreamsFavourites(
        kind: StreamKind,
        playlistId: Long?,
        categoryId: Long?,
        query: String,
    ): Int

    @Query("SELECT * FROM streams WHERE id = :id")
    suspend fun streamById(id: Long): Stream?

    /** One-shot search used by the multiview channel picker. */
    @Query(
        """
        SELECT * FROM streams
        WHERE kind = :kind
          AND (:query = '' OR name LIKE '%' || :query || '%')
        ORDER BY sortIndex ASC
        LIMIT :limit
        """,
    )
    suspend fun searchStreams(kind: StreamKind, query: String, limit: Int): List<Stream>

    @Query("UPDATE streams SET epgKey = :epgKey WHERE id = :streamId")
    suspend fun setEpgKey(streamId: Long, epgKey: String?)

    @Query("SELECT * FROM streams WHERE playlistId = :playlistId AND uid = :uid LIMIT 1")
    suspend fun streamByUid(playlistId: Long, uid: String): Stream?

    @Query("SELECT COUNT(*) FROM streams WHERE playlistId = :playlistId AND kind = :kind")
    suspend fun countByKind(playlistId: Long, kind: StreamKind): Int

    @Query("SELECT * FROM streams WHERE kind = :kind AND playlistId = :playlistId ORDER BY sortIndex ASC")
    suspend fun streamsOfPlaylist(playlistId: Long, kind: StreamKind): List<Stream>

    /** The first rows of a list, used to seed the multiview without loading 20k. */
    @Query(
        """
        SELECT * FROM streams
        WHERE playlistId = :playlistId AND kind = :kind
          AND (:categoryId IS NULL OR categoryId = :categoryId)
        ORDER BY sortIndex ASC
        LIMIT :limit
        """,
    )
    suspend fun firstStreams(
        playlistId: Long,
        kind: StreamKind,
        categoryId: Long?,
        limit: Int,
    ): List<Stream>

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

    /**
     * Updates rows in place, keeping their ids and the episodes that hang off
     * them. A full delete-and-insert on every refresh would cascade-delete the
     * cached episode lists.
     */
    @Update
    suspend fun updateStreams(streams: List<Stream>)

    @Query("DELETE FROM streams WHERE playlistId = :playlistId AND kind = :kind AND uid IN (:uids)")
    suspend fun deleteStreamsByUid(playlistId: Long, kind: StreamKind, uids: List<String>)

    @Query("DELETE FROM streams WHERE playlistId = :playlistId AND kind = :kind")
    suspend fun deleteStreamsOfKind(playlistId: Long, kind: StreamKind)

    @Query("DELETE FROM streams WHERE playlistId = :playlistId")
    suspend fun deleteStreamsOfPlaylist(playlistId: Long)

    // ------------------------------------------------------------------ episodes

    // Episodes hang off a SERIES row (`streamId`) with ON DELETE CASCADE, so
    // refreshing or deleting streams never leaves orphans behind.

    @Query("SELECT * FROM episodes WHERE streamId = :streamId ORDER BY season ASC, episodeNumber ASC")
    fun observeEpisodes(streamId: Long): Flow<List<Episode>>

    @Query("SELECT * FROM episodes WHERE streamId = :streamId ORDER BY season ASC, episodeNumber ASC")
    suspend fun episodesOfStream(streamId: Long): List<Episode>

    @Query("SELECT * FROM episodes WHERE id = :id")
    suspend fun episodeById(id: Long): Episode?

    @Query("SELECT COUNT(*) FROM episodes WHERE streamId = :streamId")
    suspend fun countEpisodesOfStream(streamId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEpisodes(episodes: List<Episode>)

    @Query("DELETE FROM episodes WHERE streamId = :streamId")
    suspend fun deleteEpisodesOfStream(streamId: Long)

    @Query("DELETE FROM episodes WHERE playlistId = :playlistId")
    suspend fun deleteEpisodesOfPlaylist(playlistId: Long)
}
