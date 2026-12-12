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
        SELECT s.* FROM streams s
        LEFT JOIN stream_stats st ON st.streamId = s.id
        WHERE s.kind = :kind
          AND s.hidden = 0
          AND (:radioOnly = 0 OR s.isRadio = 1)
          AND (:playlistId IS NULL OR s.playlistId = :playlistId)
          AND (:categoryId IS NULL OR s.categoryId = :categoryId)
          AND (:tag IS NULL OR s.tag = :tag)
          AND (:hideLocked = 0 OR s.categoryId IS NULL OR s.categoryId NOT IN (SELECT id FROM categories WHERE locked = 1))
          AND (:query = '' OR s.name LIKE '%' || :query || '%')
        ORDER BY
          CASE WHEN :qualitySort = 0 THEN 0
               WHEN st.streamId IS NOT NULL THEN 0
               WHEN (st.streamId IS NOT NULL OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% 4K %' OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% UHD %' OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% FHD %' OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% HD %' OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% SD %' OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% 1080 %' OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% 720 %') THEN 1
               ELSE 2 END ASC,
          CASE WHEN :qualitySort = 0 THEN 0
               ELSE CASE
                 WHEN st.height >= 2160 THEN 4
                 WHEN st.height >= 1080 THEN 3
                 WHEN st.height >= 720 THEN 2
                 WHEN st.height >= 480 THEN 1
                 WHEN (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% 4K %' OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% UHD %' THEN 4
                 WHEN (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% FHD %' OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% 1080 %' THEN 3
                 WHEN (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% HD %' OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% 720 %' THEN 2
                 WHEN (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% SD %' THEN 1
                 ELSE 0 END
               END DESC,
          CASE WHEN :qualitySort = 0 THEN 0 ELSE COALESCE(st.bitrateBps, 0) END DESC,
          s.manualNumber IS NULL, s.manualNumber ASC, s.sortIndex ASC
        """,
    )
    fun pagingSource(
        kind: StreamKind,
        playlistId: Long?,
        categoryId: Long?,
        tag: String?,
        radioOnly: Boolean,
        query: String,
        qualitySort: Boolean,
        hideLocked: Boolean,
    ): PagingSource<Int, Stream>

    /** The favourites-only view: here a favourite write must refresh the list. */
    @Query(
        """
        SELECT s.* FROM streams s
        LEFT JOIN stream_stats st ON st.streamId = s.id
        WHERE s.kind = :kind
          AND s.hidden = 0
          AND (:radioOnly = 0 OR s.isRadio = 1)
          AND (:playlistId IS NULL OR s.playlistId = :playlistId)
          AND (:categoryId IS NULL OR s.categoryId = :categoryId)
          AND (:tag IS NULL OR s.tag = :tag)
          AND (:hideLocked = 0 OR s.categoryId IS NULL OR s.categoryId NOT IN (SELECT id FROM categories WHERE locked = 1))
          AND (:query = '' OR s.name LIKE '%' || :query || '%')
          AND EXISTS (
                SELECT 1 FROM favourites f
                WHERE f.playlistId = s.playlistId AND f.uid = s.uid AND f.kind = s.kind
          )
        ORDER BY
          CASE WHEN :qualitySort = 0 THEN 0
               WHEN st.streamId IS NOT NULL THEN 0
               WHEN (st.streamId IS NOT NULL OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% 4K %' OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% UHD %' OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% FHD %' OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% HD %' OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% SD %' OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% 1080 %' OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% 720 %') THEN 1
               ELSE 2 END ASC,
          CASE WHEN :qualitySort = 0 THEN 0
               ELSE CASE
                 WHEN st.height >= 2160 THEN 4
                 WHEN st.height >= 1080 THEN 3
                 WHEN st.height >= 720 THEN 2
                 WHEN st.height >= 480 THEN 1
                 WHEN (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% 4K %' OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% UHD %' THEN 4
                 WHEN (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% FHD %' OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% 1080 %' THEN 3
                 WHEN (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% HD %' OR (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% 720 %' THEN 2
                 WHEN (' ' || REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(UPPER(s.name),'|',' '),'-',' '),'(',' '),')',' '),'.',' '),'/',' ') || ' ') LIKE '% SD %' THEN 1
                 ELSE 0 END
               END DESC,
          CASE WHEN :qualitySort = 0 THEN 0 ELSE COALESCE(st.bitrateBps, 0) END DESC,
          s.manualNumber IS NULL, s.manualNumber ASC, s.sortIndex ASC
        """,
    )
    fun pagingSourceFavourites(
        kind: StreamKind,
        playlistId: Long?,
        categoryId: Long?,
        tag: String?,
        radioOnly: Boolean,
        query: String,
        qualitySort: Boolean,
        hideLocked: Boolean,
    ): PagingSource<Int, Stream>

    @Query(
        """
        SELECT COUNT(*) FROM streams s
        WHERE s.kind = :kind
          AND s.hidden = 0
          AND (:radioOnly = 0 OR s.isRadio = 1)
          AND (:playlistId IS NULL OR s.playlistId = :playlistId)
          AND (:categoryId IS NULL OR s.categoryId = :categoryId)
          AND (:tag IS NULL OR s.tag = :tag)
          AND (:hideLocked = 0 OR s.categoryId IS NULL OR s.categoryId NOT IN (SELECT id FROM categories WHERE locked = 1))
          AND (:query = '' OR s.name LIKE '%' || :query || '%')
        """,
    )
    suspend fun countStreams(
        kind: StreamKind,
        playlistId: Long?,
        categoryId: Long?,
        tag: String?,
        radioOnly: Boolean,
        query: String,
        hideLocked: Boolean,
    ): Int

    @Query(
        """
        SELECT COUNT(*) FROM streams s
        WHERE s.kind = :kind
          AND s.hidden = 0
          AND (:radioOnly = 0 OR s.isRadio = 1)
          AND (:playlistId IS NULL OR s.playlistId = :playlistId)
          AND (:categoryId IS NULL OR s.categoryId = :categoryId)
          AND (:tag IS NULL OR s.tag = :tag)
          AND (:hideLocked = 0 OR s.categoryId IS NULL OR s.categoryId NOT IN (SELECT id FROM categories WHERE locked = 1))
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
        tag: String?,
        radioOnly: Boolean,
        query: String,
        hideLocked: Boolean,
    ): Int

    @Query("SELECT * FROM streams WHERE id = :id")
    suspend fun streamById(id: Long): Stream?

    /** The row another device's URL maps to, when this device has that list. */
    @Query("SELECT * FROM streams WHERE streamUrl = :url LIMIT 1")
    suspend fun streamByUrl(url: String): Stream?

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

    // ------------------------------------------------------------------ episodes

    // Episodes hang off a SERIES row (`streamId`) with ON DELETE CASCADE, so
    // refreshing or deleting streams never leaves orphans behind.

    @Query("SELECT * FROM episodes WHERE streamId = :streamId ORDER BY season ASC, episodeNumber ASC")
    fun observeEpisodes(streamId: Long): Flow<List<Episode>>

    @Query("SELECT * FROM episodes WHERE id = :id")
    suspend fun episodeById(id: Long): Episode?

    @Query("SELECT COUNT(*) FROM episodes WHERE streamId = :streamId")
    suspend fun countEpisodesOfStream(streamId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEpisodes(episodes: List<Episode>)

    @Query("DELETE FROM episodes WHERE streamId = :streamId")
    suspend fun deleteEpisodesOfStream(streamId: Long)

    // ------------------------------------------------------- user preferences

    @Query(
        """
        UPDATE streams
        SET hidden = :hidden, customName = :customName,
            manualNumber = :manualNumber, tag = :tag,
            epgOffsetMinutes = :epgOffsetMinutes,
            audioLanguage = :audioLanguage, subtitleLanguage = :subtitleLanguage,
            showOnTvHome = :showOnTvHome, forceSoftwareDecoder = :forceSoftwareDecoder,
            subtitleUri = :subtitleUri
        WHERE id = :id
        """,
    )
    suspend fun updateStreamPreferences(
        id: Long,
        hidden: Boolean,
        customName: String?,
        manualNumber: Int?,
        tag: String?,
        epgOffsetMinutes: Int,
        audioLanguage: String?,
        subtitleLanguage: String?,
        showOnTvHome: Boolean,
        forceSoftwareDecoder: Boolean,
        subtitleUri: String?,
    )

    @Query("UPDATE categories SET hidden = :hidden, customName = :customName, locked = :locked WHERE id = :id")
    suspend fun updateCategoryPreferences(id: Long, hidden: Boolean, customName: String?, locked: Boolean)

    @Query("UPDATE categories SET sortIndex = :sortIndex WHERE id = :id")
    suspend fun setCategorySortIndex(id: Long, sortIndex: Int)

    @Query("UPDATE categories SET locked = :locked WHERE id = :id")
    suspend fun setCategoryLocked(id: Long, locked: Boolean)

    @Query("SELECT DISTINCT tag FROM streams WHERE tag IS NOT NULL AND tag != '' ORDER BY tag COLLATE NOCASE")
    fun observeTags(): Flow<List<String>>

    @Query("SELECT * FROM streams WHERE kind = :kind")
    suspend fun streamsOfKind(kind: StreamKind): List<Stream>

    /** Channels the user pinned to the Android TV home row. */
    @Query("SELECT * FROM streams WHERE showOnTvHome = 1 AND hidden = 0 ORDER BY sortIndex ASC")
    suspend fun streamsForTvHome(): List<Stream>

    @Query("UPDATE streams SET hidden = 1 WHERE id IN (:ids)")
    suspend fun hideStreams(ids: List<Long>)

    @Query("UPDATE streams SET customLogoPath = :path WHERE id IN (:ids)")
    suspend fun setCustomLogoPath(ids: List<Long>, path: String)

    @Query("UPDATE streams SET customLogoPath = NULL")
    suspend fun clearCustomLogoPaths()
}
