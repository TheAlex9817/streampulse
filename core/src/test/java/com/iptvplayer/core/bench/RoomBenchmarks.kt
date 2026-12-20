package com.iptvplayer.core.bench

import androidx.paging.PagingSource
import androidx.room.Room
import androidx.room.withTransaction
import com.iptvplayer.core.data.importer.ImportFetchResult
import com.iptvplayer.core.data.importer.ImportKindMode
import com.iptvplayer.core.data.importer.ImportSpool
import com.iptvplayer.core.data.importer.PlaylistDraft
import com.iptvplayer.core.data.importer.PlaylistStaging
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.local.EpgStaging
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Favourite
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.parser.M3uParser
import java.io.ByteArrayInputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Room/JVM benchmarks for the catalogue and our room queries that dominate
 * zapping and guide sync. Real SQLite through Robolectric, in memory, with
 * the same fixtures as a 20k-channel panel.
 *
 * Run with: `./gradlew :core:testDebugUnitTest --tests '*RoomBenchmarks*' -i`
 * Keep the fixtures fixed: changing them invalidates before/after history.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomBenchmarks {

    private fun database(): AppDatabase =
        Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()

    private fun seedPlaylist(db: AppDatabase): Long = runBlocking {
        db.playlistDao().insert(
            Playlist(name = "bench", type = PlaylistType.M3U, url = "http://127.0.0.1/list.m3u"),
        )
    }

    private fun streams(playlistId: Long, categoryIds: List<Long>, count: Int): List<Stream> =
        (0 until count).map { index ->
            val quality = when (index % 10) {
                0 -> "4K"
                1 -> "FHD"
                2, 3 -> "HD"
                else -> "SD"
            }
            Stream(
                playlistId = playlistId,
                categoryId = categoryIds[index % categoryIds.size],
                kind = StreamKind.LIVE,
                uid = "http://127.0.0.1:8080/live/user/pass/$index.ts",
                remoteId = index.toString(),
                name = "Channel $index $quality",
                streamUrl = "http://127.0.0.1:8080/live/user/pass/$index.ts",
                logoUrl = "http://127.0.0.1:8000/logo/$index.png",
                epgKey = "ch${index % 200}",
                channelNumber = index + 1,
                sortIndex = index,
            )
        }

    @Test
    fun `catalog and zapping benchmarks on 20k channels`() {
        val db = database()
        try {
            val playlistId = seedPlaylist(db)
            val seeded = runBlocking {
                val categoryIds = (0 until 40).map { index ->
                    db.catalogDao().insertCategory(
                        Category(
                            playlistId = playlistId,
                            name = "Group $index",
                            kind = StreamKind.LIVE,
                            sortIndex = index,
                        ),
                    )
                }
                val streams = streams(playlistId, categoryIds, 20_000)
                db.catalogDao().insertStreams(streams)
                assertEquals(20_000, db.catalogDao().streamsOfKind(StreamKind.LIVE).size)
                streams
            }
            val channels = runBlocking { db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE) }
            val middle = channels[10_000]

            // Fixed favourites fixture: 20 of the 20k channels, spread across the list.
            runBlocking {
                seeded.filterIndexed { index, _ -> index % 1_000 == 0 }.forEach { stream ->
                    db.favouriteDao().insert(
                        Favourite(playlistId = stream.playlistId, uid = stream.uid, kind = stream.kind),
                    )
                }
                assertEquals(20, db.favouriteDao().all().size)
            }

            Bench.measure("catalog streamsOfPlaylist 20k") {
                runBlocking { db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE).size }
            }

            Bench.measure("catalog paging first page 20k") {
                runBlocking {
                    val page = db.catalogDao().pagingSource(
                        kind = StreamKind.LIVE,
                        playlistId = playlistId,
                        categoryId = null,
                        tag = null,
                        radioOnly = false,
                        query = "",
                        qualitySort = false,
                        hideLocked = false,
                    ).load(PagingSource.LoadParams.Refresh(key = 0, loadSize = 60, placeholdersEnabled = false))
                    val data = (page as PagingSource.LoadResult.Page).data.size
                    assertTrue(data > 0)
                    data
                }
            }

            Bench.measure("catalog count 20k") {
                runBlocking {
                    db.catalogDao().countStreams(
                        kind = StreamKind.LIVE,
                        playlistId = playlistId,
                        categoryId = null,
                        tag = null,
                        radioOnly = false,
                        query = "",
                        hideLocked = false,
                    )
                }
            }

            Bench.measure("catalog favourites paging first page 20k") {
                runBlocking {
                    val page = db.catalogDao().pagingSourceFavourites(
                        kind = StreamKind.LIVE,
                        playlistId = playlistId,
                        categoryId = null,
                        tag = null,
                        radioOnly = false,
                        query = "",
                        qualitySort = false,
                        hideLocked = false,
                    ).load(PagingSource.LoadParams.Refresh(key = 0, loadSize = 60, placeholdersEnabled = false))
                    val data = (page as PagingSource.LoadResult.Page).data.size
                    assertEquals(20, data)
                    data
                }
            }

            Bench.measure("catalog favourites count 20k") {
                runBlocking {
                    val count = db.catalogDao().countStreamsFavourites(
                        kind = StreamKind.LIVE,
                        playlistId = playlistId,
                        categoryId = null,
                        tag = null,
                        radioOnly = false,
                        query = "",
                        hideLocked = false,
                    )
                    assertEquals(20, count)
                    count
                }
            }

            Bench.measure("catalog paging quality 20k") {
                runBlocking {
                    val page = db.catalogDao().pagingSource(
                        kind = StreamKind.LIVE,
                        playlistId = playlistId,
                        categoryId = null,
                        tag = null,
                        radioOnly = false,
                        query = "",
                        qualitySort = true,
                        hideLocked = false,
                    ).load(PagingSource.LoadParams.Refresh(key = 0, loadSize = 60, placeholdersEnabled = false))
                    (page as PagingSource.LoadResult.Page).data.size
                }
            }

            Bench.measure("catalog paging search HD 20k") {
                runBlocking {
                    val page = db.catalogDao().pagingSource(
                        kind = StreamKind.LIVE,
                        playlistId = playlistId,
                        categoryId = null,
                        tag = null,
                        radioOnly = false,
                        query = "HD",
                        qualitySort = false,
                        hideLocked = false,
                    ).load(PagingSource.LoadParams.Refresh(key = 0, loadSize = 60, placeholdersEnabled = false))
                    (page as PagingSource.LoadResult.Page).data.size
                }
            }

            Bench.measure("zapping streamsOfPlaylist+scan 20k") {
                runBlocking {
                    db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE)
                        .firstOrNull { (it.manualNumber ?: it.channelNumber) == 19_999 }?.id
                }
            }

            Bench.measure("zapping findByNumber scan 20k") {
                channels.firstOrNull { (it.manualNumber ?: it.channelNumber) == 19_999 }?.id
            }

            Bench.measure("zapping next indexOfFirst 20k") {
                val index = channels.indexOfFirst { it.id == middle.id }
                channels[(index + 1 + channels.size) % channels.size].id
            }

            Bench.measure("zapping neighbours DAO 20k") {
                runBlocking {
                    val previous = db.catalogDao().previousStream(StreamKind.LIVE, playlistId, null, middle.providerOrder)
                    val next = db.catalogDao().nextStream(StreamKind.LIVE, playlistId, null, middle.providerOrder)
                    (previous?.id ?: 0L) to (next?.id ?: 0L)
                }
            }

            Bench.measure(
                name = "catalog import 20k streams",
                prepare = { runBlocking { db.catalogDao().deleteStreamsOfKind(playlistId, StreamKind.LIVE) } },
            ) {
                runBlocking { db.catalogDao().insertStreams(seeded) }
                20_000
            }
        } finally {
            db.close()
        }
    }

    /**
     * The M7 phase 0 baseline for the streaming import: parsing the fixed 20k
     * fixture and writing every row to a temp staging table while the import
     * transaction is open. Phase 1 adds the apply-diff half and has to beat
     * this number without holding the writer lock across the network.
     */
    @Test
    fun `catalog import parse and stage benchmark on 20k streams`() {
        val db = database()
        try {
            val playlistId = seedPlaylist(db)
            val parser = M3uParser()
            val fixture = playlistFixture(20_000).toByteArray(Charsets.UTF_8)
            val database = db.openHelper.writableDatabase
            database.execSQL(
                """
                CREATE TEMP TABLE import_staging (
                    playlistId INTEGER NOT NULL,
                    uid TEXT NOT NULL,
                    name TEXT NOT NULL,
                    url TEXT NOT NULL,
                    epgKey TEXT,
                    groupName TEXT,
                    ordinal INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            Bench.measure(
                name = "catalog import parse+stage 20k",
                runs = 5,
                warmup = 1,
                prepare = { database.execSQL("DELETE FROM import_staging") },
            ) {
                runBlocking {
                    db.withTransaction {
                        val statement = database.compileStatement(
                            """
                            INSERT INTO import_staging
                                (playlistId, uid, name, url, epgKey, groupName, ordinal)
                            VALUES (?, ?, ?, ?, ?, ?, ?)
                            """.trimIndent(),
                        )
                        var ordinal = 0
                        try {
                            parser.parse(ByteArrayInputStream(fixture)) { entry ->
                                statement.clearBindings()
                                statement.bindLong(1, playlistId)
                                statement.bindString(2, entry.url)
                                statement.bindString(3, entry.name)
                                statement.bindString(4, entry.url)
                                if (entry.tvgId == null) {
                                    statement.bindNull(5)
                                } else {
                                    statement.bindString(5, entry.tvgId)
                                }
                                if (entry.group == null) {
                                    statement.bindNull(6)
                                } else {
                                    statement.bindString(6, entry.group)
                                }
                                statement.bindLong(7, ordinal.toLong())
                                statement.executeInsert()
                                ordinal++
                            }
                        } finally {
                            statement.close()
                        }
                        ordinal
                    }
                }
            }
            val staged = database.query("SELECT COUNT(*) FROM import_staging").use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else 0
            }
            assertEquals(20_000, staged)
        } finally {
            db.close()
        }
    }

    /**
     * M7 phase 1 apply-diff benchmark: temp staging load + SQL diff + writes on
     * the fixed 20k fixture, with the parse/network half excluded.
     */
    @Test
    fun `catalog import apply diff benchmark on 20k streams`() {
        val db = database()
        val context = RuntimeEnvironment.getApplication()
        val playlistId = runBlocking { seedPlaylist(db) }
        val spool = ImportSpool.create(context)
        val categories = LinkedHashSet<String>()
        var ordinal = 0
        M3uParser().parse(
            ByteArrayInputStream(playlistFixture(20_000).toByteArray(Charsets.UTF_8)),
        ) { entry ->
            val group = entry.group?.takeIf { it.isNotBlank() } ?: "Uncategorised"
            if (categories.add(group)) spool.category(StreamKind.LIVE, null, group)
            spool.draft(
                StreamKind.LIVE,
                ordinal++,
                PlaylistDraft(
                    uid = entry.url,
                    remoteId = null,
                    name = entry.name,
                    url = entry.url,
                    logoUrl = entry.logoUrl,
                    epgKey = entry.tvgId?.takeIf { it.isNotBlank() },
                    tvgName = entry.tvgName,
                    channelNumber = entry.channelNumber,
                    categoryRemoteId = null,
                    categoryName = group,
                    catchupSource = entry.catchupSource,
                    catchupDays = entry.catchupDays,
                    catchupType = entry.catchupType,
                    isRadio = false,
                ),
            )
        }
        spool.close()
        try {
            val playlist = runBlocking { db.playlistDao().byId(playlistId)!! }
            val fetch = ImportFetchResult(
                spool = spool,
                modes = mapOf(StreamKind.LIVE to ImportKindMode.REPLACE),
                epgUrls = emptyList(),
            )
            val staging = PlaylistStaging(db)
            val database = db.openHelper.writableDatabase
            Bench.measure(
                name = "catalog import apply diff 20k",
                runs = 5,
                warmup = 1,
                prepare = {
                    database.execSQL(
                        "DELETE FROM streams WHERE playlistId = ?",
                        arrayOf<Any?>(playlistId),
                    )
                    database.execSQL(
                        "DELETE FROM categories WHERE playlistId = ?",
                        arrayOf<Any?>(playlistId),
                    )
                },
            ) {
                val result = runBlocking {
                    db.withTransaction { staging.apply(playlist, fetch) }
                }
                assertEquals(20_000, result.live)
                result
            }
        } finally {
            spool.delete()
            db.close()
        }
    }

    /**
     * M7 phase 2 apply-diff benchmark: refresh the fixed 20k catalogue with one
     * extra channel inserted at the top of the provider list.
     */
    @Test
    fun `catalog import insert at top 20k apply diff benchmark`() {
        val db = database()
        val context = RuntimeEnvironment.getApplication()
        val playlistId = runBlocking { seedPlaylist(db) }
        val topUrl = "http://127.0.0.1:8080/live/user/pass/new-top.ts"
        val topEntry = "#EXTINF:-1 tvg-id=\"new-top\" tvg-name=\"New Top SD\"" +
            " group-title=\"Group 0\" tvg-logo=\"http://127.0.0.1:8000/logo/new.png\"" +
            " tvg-chno=\"0\",New Top SD\n$topUrl"
        val baseSpool = stageSpool(context, playlistFixture(20_000))
        val topSpool = stageSpool(context, playlistFixture(20_000, topEntry))
        try {
            val playlist = runBlocking { db.playlistDao().byId(playlistId)!! }
            val staging = PlaylistStaging(db)
            val baseFetch = ImportFetchResult(
                spool = baseSpool,
                modes = mapOf(StreamKind.LIVE to ImportKindMode.REPLACE),
                epgUrls = emptyList(),
            )
            val topFetch = ImportFetchResult(
                spool = topSpool,
                modes = mapOf(StreamKind.LIVE to ImportKindMode.REPLACE),
                epgUrls = emptyList(),
            )
            val database = db.openHelper.writableDatabase
            fun resetToBase() {
                database.execSQL("DELETE FROM streams WHERE playlistId = ?", arrayOf<Any?>(playlistId))
                database.execSQL("DELETE FROM categories WHERE playlistId = ?", arrayOf<Any?>(playlistId))
                runBlocking {
                    db.withTransaction { staging.apply(playlist, baseFetch) }
                }
            }
            Bench.measure(
                name = "catalog import insert at top 20k",
                runs = 5,
                warmup = 1,
                prepare = { resetToBase() },
            ) {
                val result = runBlocking {
                    db.withTransaction { staging.apply(playlist, topFetch) }
                }
                assertEquals(20_001, result.live)
                result
            }
            val ordered = runBlocking {
                db.catalogDao().firstStreams(playlistId, StreamKind.LIVE, null, 3)
            }
            assertEquals("New Top SD", ordered.first().name)
            assertEquals("Channel 0 4K", ordered[1].name)
            assertEquals("Channel 1 FHD", ordered[2].name)

            // Verify write count outside the timed loop: the top insertion
            // must write the new row only, not rewrite the other 20k rows.
            resetToBase()
            database.execSQL(
                "CREATE TABLE stream_write_counter (updates INTEGER NOT NULL, inserts INTEGER NOT NULL, deletes INTEGER NOT NULL)",
            )
            database.execSQL("INSERT INTO stream_write_counter VALUES (0, 0, 0)")
            database.execSQL(
                "CREATE TRIGGER count_stream_update AFTER UPDATE ON streams " +
                    "BEGIN UPDATE stream_write_counter SET updates = updates + 1; END",
            )
            database.execSQL(
                "CREATE TRIGGER count_stream_insert AFTER INSERT ON streams " +
                    "BEGIN UPDATE stream_write_counter SET inserts = inserts + 1; END",
            )
            database.execSQL(
                "CREATE TRIGGER count_stream_delete AFTER DELETE ON streams " +
                    "BEGIN UPDATE stream_write_counter SET deletes = deletes + 1; END",
            )
            val counted = runBlocking { db.withTransaction { staging.apply(playlist, topFetch) } }
            assertEquals(20_001, counted.live)
            fun writes(column: String): Int = database.query("SELECT $column FROM stream_write_counter")
                .use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    cursor.getInt(0)
                }
            assertEquals(0, writes("updates"))
            assertEquals(1, writes("inserts"))
            assertEquals(0, writes("deletes"))
        } finally {
            baseSpool.delete()
            topSpool.delete()
            db.close()
        }
    }

    private fun stageSpool(context: android.content.Context, fixture: String): ImportSpool {
        val spool = ImportSpool.create(context)
        val categories = LinkedHashSet<String>()
        var ordinal = 0
        M3uParser().parse(ByteArrayInputStream(fixture.toByteArray(Charsets.UTF_8))) { entry ->
            val group = entry.group?.takeIf { it.isNotBlank() } ?: "Uncategorised"
            if (categories.add(group)) spool.category(StreamKind.LIVE, null, group)
            spool.draft(
                StreamKind.LIVE,
                ordinal++,
                PlaylistDraft(
                    uid = entry.url,
                    remoteId = null,
                    name = entry.name,
                    url = entry.url,
                    logoUrl = entry.logoUrl,
                    epgKey = entry.tvgId?.takeIf { it.isNotBlank() },
                    tvgName = entry.tvgName,
                    channelNumber = entry.channelNumber,
                    categoryRemoteId = null,
                    categoryName = group,
                    catchupSource = entry.catchupSource,
                    catchupDays = entry.catchupDays,
                    catchupType = entry.catchupType,
                    isRadio = false,
                ),
            )
        }
        spool.close()
        return spool
    }

    private fun playlistFixture(count: Int, topEntry: String? = null): String = buildString {
        append("#EXTM3U url-tvg=\"http://127.0.0.1/guide.xml\"\n")
        if (topEntry != null) append(topEntry).append('\n')
        for (index in 0 until count) {
            val quality = when (index % 10) {
                0 -> "4K"
                1 -> "FHD"
                2, 3 -> "HD"
                else -> "SD"
            }
            append("#EXTINF:-1 tvg-id=\"ch${index % 200}\" tvg-name=\"Channel $index $quality\"")
            append(" group-title=\"Group ${index % 40}\" tvg-logo=\"http://127.0.0.1:8000/logo/$index.png\"")
            append(" tvg-chno=\"${index + 1}\",Channel $index $quality\n")
            append("http://127.0.0.1:8080/live/user/pass/$index.ts\n")
        }
    }

    private val programmeBase = 1_790_000_000_000L
    private val programmeStep = 30 * 60_000L
    private val channelCount = 200
    private val programmesPerChannel = 100
    private val programmeWindow = programmeStep * programmesPerChannel

    private fun programmes(playlistId: Long): List<EpgProgram> = buildList {
        for (index in 0 until channelCount * programmesPerChannel) {
            val channel = index % channelCount
            val slot = index / channelCount
            val start = programmeBase + slot * programmeStep
            add(
                EpgProgram(
                    playlistId = playlistId,
                    xmltvChannelId = "ch$channel",
                    title = if (index % 7 == 0) "News $index" else "Programme $index",
                    description = "A synthetic description for benchmark $index",
                    startUtc = start,
                    endUtc = start + programmeStep,
                ),
            )
        }
    }

    @Test
    fun `epg benchmarks on 20k programmes`() {
        val db = database()
        try {
            val playlistId = seedPlaylist(db)
            val seeded = programmes(playlistId)
            runBlocking {
                db.epgDao().insertPrograms(seeded)
                assertEquals(20_000, db.epgDao().programCount(playlistId))
            }

            val now = programmeBase + 10 * 60_000L
            val windowStart = programmeBase
            val windowEnd = programmeBase + programmeWindow

            Bench.measure("epg observeNowPlaying 20k") {
                runBlocking { db.epgDao().observeNowPlaying(now).first().size }
            }

            Bench.measure("epg upcoming nowNext 20k") {
                runBlocking { db.epgDao().upcoming(playlistId, "ch0", now, limit = 3).size }
            }

            Bench.measure("epg currentProgram 20k") {
                runBlocking { db.epgDao().currentProgram(playlistId, "ch199", now)?.title }
            }

            val staging = EpgStaging(db)
            val batches = seeded.chunked(1_000)
            Bench.measure(
                name = "epg import 20k append+swap",
                runs = 5,
                warmup = 1,
            ) {
                runBlocking {
                    staging.clear(playlistId)
                    batches.forEach { staging.append(it) }
                    staging.swap(playlistId, windowStart, windowEnd)
                    db.epgDao().programCount(playlistId)
                }
            }
        } finally {
            db.close()
        }
    }
}
