package com.iptvplayer.core.data.local

import androidx.paging.PagingSource
import androidx.room.Room
import com.iptvplayer.core.data.local.dao.CatalogDao
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.Favourite
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.model.StreamStats
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The favourites view is the plain catalogue filtered by favourite identity
 * (playlist, uid, kind). The plain paging source is the independent oracle:
 * whatever it returns, filtered by the favourite set, must be exactly the
 * favourites page in the same order, and the favourites count must match it.
 *
 * The fixture repeats uids across playlists and kinds and mixes hidden,
 * radio, tagged, locked-category and quality-ranked streams so a join that
 * drops one of those keys changes the result.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CatalogDaoFavouritesTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: CatalogDao

    private var p1: Long = 0
    private var p2: Long = 0
    private var liveNews: Long = 0
    private var liveLocked: Long = 0
    private var p2Live: Long = 0

    private val pageSize = 1_000

    private data class Filters(
        val kind: StreamKind,
        val playlistId: Long? = null,
        val categoryId: Long? = null,
        val tag: String? = null,
        val radioOnly: Boolean = false,
        val query: String = "",
        val qualitySort: Boolean = false,
        val hideLocked: Boolean = false,
    )

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.catalogDao()
        p1 = db.playlistDao().insert(
            Playlist(name = "p1", type = PlaylistType.M3U, url = "http://127.0.0.1/1.m3u"),
        )
        p2 = db.playlistDao().insert(
            Playlist(name = "p2", type = PlaylistType.M3U, url = "http://127.0.0.1/2.m3u"),
        )
        liveNews = dao.insertCategory(Category(playlistId = p1, name = "News", kind = StreamKind.LIVE))
        liveLocked = dao.insertCategory(
            Category(playlistId = p1, name = "Locked", kind = StreamKind.LIVE, locked = true),
        )
        p2Live = dao.insertCategory(Category(playlistId = p2, name = "Live", kind = StreamKind.LIVE))
        val moviesP1 = dao.insertCategory(Category(playlistId = p1, name = "Movies", kind = StreamKind.MOVIE))
        val moviesP2 = dao.insertCategory(Category(playlistId = p2, name = "Movies", kind = StreamKind.MOVIE))
        val seriesP1 = dao.insertCategory(Category(playlistId = p1, name = "Series", kind = StreamKind.SERIES))

        fun stream(
            playlistId: Long,
            categoryId: Long?,
            kind: StreamKind,
            uid: String,
            name: String,
            sortIndex: Int,
            hidden: Boolean = false,
            radio: Boolean = false,
            tag: String? = null,
        ) = Stream(
            playlistId = playlistId,
            categoryId = categoryId,
            kind = kind,
            uid = uid,
            name = name,
            streamUrl = "http://127.0.0.1/$playlistId/$kind/$uid.ts",
            sortIndex = sortIndex,
            hidden = hidden,
            isRadio = radio,
            tag = tag,
            providerOrder = sortIndex.toLong(),
        )

        val streams = listOf(
            stream(p1, liveNews, StreamKind.LIVE, "shared", "P1 Shared Live SD", 0),
            stream(p1, liveNews, StreamKind.LIVE, "radio", "P1 Radio", 1, radio = true),
            stream(p1, liveLocked, StreamKind.LIVE, "locked", "P1 Locked HD", 2),
            stream(p1, liveNews, StreamKind.LIVE, "hidden", "P1 Hidden", 3, hidden = true),
            stream(p1, liveNews, StreamKind.LIVE, "tagged", "P1 Tagged 4K", 4, tag = "sport"),
            stream(p1, liveNews, StreamKind.LIVE, "plain", "P1 Plain", 5),
            stream(p1, moviesP1, StreamKind.MOVIE, "shared", "P1 Movie Shared", 6),
            stream(p1, moviesP1, StreamKind.MOVIE, "movie", "P1 Movie FHD", 7),
            stream(p1, seriesP1, StreamKind.SERIES, "series", "P1 Series", 8),
            // Same uid as p1 rows: the playlist is part of the favourite identity.
            stream(p2, p2Live, StreamKind.LIVE, "shared", "P2 Shared Live", 0),
            stream(p2, p2Live, StreamKind.LIVE, "p2", "P2 Live FHD", 1),
            stream(p2, moviesP2, StreamKind.MOVIE, "shared", "P2 Movie Shared", 2),
        )
        dao.insertStreams(streams)

        val byKey = StreamKind.values()
            .flatMap { dao.streamsOfKind(it) }
            .associateBy { Triple(it.playlistId, it.uid, it.kind) }
        fun favourite(
            playlistId: Long,
            uid: String,
            kind: StreamKind,
        ) = Favourite(playlistId = playlistId, uid = uid, kind = kind)

        listOf(
            favourite(p1, "shared", StreamKind.LIVE),
            favourite(p2, "shared", StreamKind.LIVE),
            favourite(p1, "radio", StreamKind.LIVE),
            favourite(p1, "locked", StreamKind.LIVE),
            favourite(p1, "hidden", StreamKind.LIVE),
            favourite(p1, "tagged", StreamKind.LIVE),
            favourite(p1, "shared", StreamKind.MOVIE),
            favourite(p2, "shared", StreamKind.MOVIE),
            favourite(p1, "series", StreamKind.SERIES),
            favourite(p2, "p2", StreamKind.LIVE),
        ).forEach { db.favouriteDao().insert(it) }

        // Measured quality on two streams so qualitySort reorders the page.
        db.streamStatsDao().upsert(StreamStats(byKey.getValue(Triple(p1, "tagged", StreamKind.LIVE)).id, 3840, 2160, 25_000_000, 1L))
        db.streamStatsDao().upsert(StreamStats(byKey.getValue(Triple(p1, "plain", StreamKind.LIVE)).id, 1920, 1080, 8_000_000, 1L))
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun favouriteKeys(): Set<Triple<Long, String, StreamKind>> = runBlocking {
        db.favouriteDao().all().map { Triple(it.playlistId, it.uid, it.kind) }.toSet()
    }

    private fun plain(filters: Filters): List<Stream> = runBlocking {
        val page = dao.pagingSource(
            kind = filters.kind,
            playlistId = filters.playlistId,
            categoryId = filters.categoryId,
            tag = filters.tag,
            radioOnly = filters.radioOnly,
            query = filters.query,
            qualitySort = filters.qualitySort,
            hideLocked = filters.hideLocked,
        ).load(PagingSource.LoadParams.Refresh(key = 0, loadSize = pageSize, placeholdersEnabled = false))
        (page as PagingSource.LoadResult.Page).data
    }

    private fun favourites(filters: Filters): List<Stream> = runBlocking {
        val page = dao.pagingSourceFavourites(
            kind = filters.kind,
            playlistId = filters.playlistId,
            categoryId = filters.categoryId,
            tag = filters.tag,
            radioOnly = filters.radioOnly,
            query = filters.query,
            qualitySort = filters.qualitySort,
            hideLocked = filters.hideLocked,
        ).load(PagingSource.LoadParams.Refresh(key = 0, loadSize = pageSize, placeholdersEnabled = false))
        (page as PagingSource.LoadResult.Page).data
    }

    private fun favouritesCount(filters: Filters): Int = runBlocking {
        dao.countStreamsFavourites(
            kind = filters.kind,
            playlistId = filters.playlistId,
            categoryId = filters.categoryId,
            tag = filters.tag,
            radioOnly = filters.radioOnly,
            query = filters.query,
            hideLocked = filters.hideLocked,
        )
    }

    /** Rows and order come from the plain list filtered by favourite identity; count must agree. */
    private fun assertMatches(filters: Filters) {
        val keys = favouriteKeys()
        val expected = plain(filters).filter { Triple(it.playlistId, it.uid, it.kind) in keys }
        val actual = favourites(filters)
        assertEquals("rows and order for $filters", expected.map { it.id }, actual.map { it.id })
        assertEquals("count for $filters", expected.size, favouritesCount(filters))
    }

    @Test
    fun `favourites page and count match the filtered plain list for every kind`() {
        StreamKind.values().forEach { kind -> assertMatches(Filters(kind)) }
    }

    @Test
    fun `favourites are scoped by playlist when uids repeat`() {
        assertMatches(Filters(StreamKind.LIVE, playlistId = p1))
        assertMatches(Filters(StreamKind.LIVE, playlistId = p2))
        // Across playlists the repeated uid is two distinct favourites.
        assertEquals(2, favourites(Filters(StreamKind.LIVE)).count { it.uid == "shared" })
    }

    @Test
    fun `favourites exclude hidden streams and honour the locked category filter`() {
        assertMatches(Filters(StreamKind.LIVE, hideLocked = true))
        assertMatches(Filters(StreamKind.LIVE, hideLocked = false))
        assertEquals(0, favourites(Filters(StreamKind.LIVE)).count { it.uid == "hidden" })
        assertEquals(0, favourites(Filters(StreamKind.LIVE, hideLocked = true)).count { it.categoryId == liveLocked })
    }

    @Test
    fun `favourites honour query tag radio and category filters`() {
        assertMatches(Filters(StreamKind.LIVE, query = "HD"))
        assertMatches(Filters(StreamKind.LIVE, tag = "sport"))
        assertMatches(Filters(StreamKind.LIVE, radioOnly = true))
        assertMatches(Filters(StreamKind.LIVE, categoryId = liveNews))
        assertMatches(Filters(StreamKind.MOVIE, categoryId = null))
    }

    @Test
    fun `favourites keep the quality order`() {
        assertMatches(Filters(StreamKind.LIVE, qualitySort = true))
        assertMatches(Filters(StreamKind.LIVE, qualitySort = true, playlistId = p1))
        assertMatches(Filters(StreamKind.MOVIE, qualitySort = true))
    }
}
