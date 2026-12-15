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
 * Pins the catalogue paging order, especially the quality sort and the
 * punctuation/token rules used to infer quality from channel names.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CatalogPagingOrderTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: CatalogDao
    private var playlistId: Long = 0
    private var categoryId: Long = 0

    private val names = listOf(
        "Plain SD",
        "Sports 4K",
        "News FHD",
        "Kids.HD",
        "Odd FHD1080",
        "Measured 720",
        "Measured HD",
        "Measured low",
        "Unmarked",
        "Cinema UHD",
        "HDR (1080)",
    )

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.catalogDao()
        playlistId = db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.M3U, url = "http://127.0.0.1/list.m3u"),
        )
        categoryId = dao.insertCategory(
            Category(playlistId = playlistId, name = "All", kind = StreamKind.LIVE),
        )
        dao.insertStreams(
            names.mapIndexed { index, name ->
                Stream(
                    playlistId = playlistId,
                    categoryId = categoryId,
                    kind = StreamKind.LIVE,
                    uid = "uid:$index",
                    name = name,
                    streamUrl = "http://127.0.0.1/$index.ts",
                    sortIndex = index,
                )
            },
        )
        val streams = dao.streamsOfPlaylist(playlistId, StreamKind.LIVE).associateBy { it.name }
        db.streamStatsDao().upsert(
            StreamStats(streams.getValue("Measured 720").id, 3840, 2160, 25_000_000, 1L),
        )
        db.streamStatsDao().upsert(
            StreamStats(streams.getValue("Measured HD").id, 1920, 1080, 8_000_000, 1L),
        )
        db.streamStatsDao().upsert(
            StreamStats(streams.getValue("Measured low").id, 854, 480, 1_000_000, 1L),
        )
        listOf("Plain SD", "Sports 4K", "News FHD").forEach { name ->
            db.favouriteDao().insert(
                Favourite(playlistId = playlistId, uid = streams.getValue(name).uid, kind = StreamKind.LIVE),
            )
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun load(
        qualitySort: Boolean,
        favouritesOnly: Boolean = false,
    ): List<String> = runBlocking {
        val source = if (favouritesOnly) {
            dao.pagingSourceFavourites(
                kind = StreamKind.LIVE,
                playlistId = playlistId,
                categoryId = null,
                tag = null,
                radioOnly = false,
                query = "",
                qualitySort = qualitySort,
                hideLocked = false,
            )
        } else {
            dao.pagingSource(
                kind = StreamKind.LIVE,
                playlistId = playlistId,
                categoryId = null,
                tag = null,
                radioOnly = false,
                query = "",
                qualitySort = qualitySort,
                hideLocked = false,
            )
        }
        val page = source.load(
            PagingSource.LoadParams.Refresh(key = 0, loadSize = 50, placeholdersEnabled = false),
        ) as PagingSource.LoadResult.Page
        page.data.map { it.name }
    }

    @Test
    fun `default order follows playlist sort index`() {
        assertEquals(names, load(qualitySort = false))
    }

    @Test
    fun `quality order puts measured streams first then name quality`() {
        assertEquals(
            listOf(
                "Measured 720",
                "Measured HD",
                "Measured low",
                "Sports 4K",
                "Cinema UHD",
                "News FHD",
                "HDR (1080)",
                "Kids.HD",
                "Plain SD",
                "Odd FHD1080",
                "Unmarked",
            ),
            load(qualitySort = true),
        )
    }

    @Test
    fun `favourites keep the same quality order`() {
        assertEquals(
            listOf("Sports 4K", "News FHD", "Plain SD"),
            load(qualitySort = true, favouritesOnly = true),
        )
    }
}
