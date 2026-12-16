package com.iptvplayer.core.data.importer

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.room.withTransaction
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.remote.CertificatePolicy
import com.iptvplayer.core.data.remote.HttpDownloads
import com.iptvplayer.core.data.remote.StalkerClient
import com.iptvplayer.core.data.remote.XtreamClient
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Characterization of [PlaylistImporter.refresh] before the M7 rebuild.
 *
 * These pin the behaviour the streaming pipeline must keep: a 304 and an empty
 * answer never touch the stored catalogue, a failure in a later kind rolls the
 * whole import back, cancellation propagates without being recorded as an
 * error, duplicate M3U URLs import once, categories are created (and reused),
 * and the provider never rewrites user-owned columns.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaylistImporterTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var settings: SettingsRepository
    private lateinit var importer: PlaylistImporter
    private lateinit var server: MockWebServer

    @Before
    fun setUp() = runBlocking {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dir = Files.createTempDirectory("playlist-importer").toFile()
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            File(dir, "settings.preferences_pb")
        }
        settings = SettingsRepository(dataStore)
        importer = importerWith(OkHttpClient())
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
        scope.cancel()
        db.close()
    }

    private fun importerWith(client: OkHttpClient) = PlaylistImporter(
        context = context,
        db = db,
        downloads = HttpDownloads(client),
        xtreamClient = XtreamClient(client, client),
        stalkerClient = StalkerClient(client),
        settings = settings,
        certificatePolicy = CertificatePolicy(),
    )

    private suspend fun playlist(
        type: PlaylistType = PlaylistType.M3U,
        url: String = server.url("/list.m3u").toString(),
        username: String? = null,
        password: String? = null,
        etag: String? = null,
        liveCount: Int = 0,
    ): Playlist {
        val draft = Playlist(
            name = "p",
            type = type,
            url = url,
            username = username,
            password = password,
            etag = etag,
            liveCount = liveCount,
        )
        return draft.copy(id = db.playlistDao().insert(draft))
    }

    private fun enqueue(body: String) {
        server.enqueue(MockResponse().setBody(body))
    }

    private fun extInf(name: String, url: String, group: String? = null): String {
        val groupAttr = group?.let { " group-title=\"$it\"" }.orEmpty()
        return "#EXTINF:-1$groupAttr,$name\n$url"
    }

    private fun m3u(vararg entries: String): String =
        buildString {
            append("#EXTM3U\n")
            entries.forEach { append(it).append('\n') }
        }

    private suspend fun stored(playlistId: Long, kind: StreamKind = StreamKind.LIVE): List<Stream> =
        db.catalogDao().streamsOfPlaylist(playlistId, kind)

    private suspend fun errorOf(playlist: Playlist): String? =
        db.playlistDao().byId(playlist.id)?.lastError

    @Test
    fun `a 304 answer keeps the stored catalogue and sends the validator`() = runBlocking {
        val p = playlist(etag = "v1", liveCount = 1)
        db.catalogDao().insertStreams(
            listOf(
                Stream(
                    playlistId = p.id,
                    kind = StreamKind.LIVE,
                    uid = "http://old/1.ts",
                    name = "Old channel",
                    streamUrl = "http://old/1.ts",
                ),
            ),
        )
        server.enqueue(MockResponse().setResponseCode(304))

        val result = importer.refresh(p)

        assertTrue(result.notModified)
        assertEquals(1, result.live)
        assertEquals("v1", server.takeRequest().getHeader("If-None-Match"))
        assertEquals(listOf("Old channel"), stored(p.id).map { it.name })
        assertNull(errorOf(p))
    }

    @Test
    fun `an empty answer is a failure and keeps the stored channels`() = runBlocking {
        val p = playlist()
        db.catalogDao().insertStreams(
            listOf(
                Stream(
                    playlistId = p.id,
                    kind = StreamKind.LIVE,
                    uid = "http://old/1.ts",
                    name = "Old channel",
                    streamUrl = "http://old/1.ts",
                ),
            ),
        )
        enqueue("#EXTM3U\n")

        try {
            importer.refresh(p)
            fail("an empty playlist must not be imported as success")
        } catch (expected: IOException) {
            assertTrue(expected.message.orEmpty().contains("no channels"))
        }

        assertEquals(listOf("Old channel"), stored(p.id).map { it.name })
        assertEquals("The provider returned no channels", errorOf(p))
    }

    @Test
    fun `a failure in a later kind rolls the whole import back`() = runBlocking {
        val p = playlist(
            type = PlaylistType.XTREAM,
            url = server.url("/").toString().trimEnd('/'),
            username = "user",
            password = "pass",
            liveCount = 1,
        )
        db.catalogDao().insertStreams(
            listOf(
                Stream(
                    playlistId = p.id,
                    kind = StreamKind.LIVE,
                    uid = "live:99",
                    remoteId = "99",
                    name = "Old live",
                    streamUrl = "http://panel/live/99.ts",
                ),
            ),
        )
        enqueue(
            """
            {"user_info":{"auth":1,"status":"Active","username":"user",
             "allowed_output_formats":["ts"]},"server_info":{"timezone":"UTC"}}
            """.trimIndent(),
        )
        enqueue("""[{"category_id":"1","category_name":"Sports"}]""")
        enqueue("""[{"stream_id":1,"name":"New live","category_id":"1"}]""")
        enqueue("""[{"category_id":"2","category_name":"Movies"}]""")
        server.enqueue(MockResponse().setResponseCode(500))

        try {
            importer.refresh(p)
            fail("the movie catalogue answered 500")
        } catch (expected: IOException) {
            assertTrue(expected.message.orEmpty().contains("500"))
        }

        // The live rows written before the failure were rolled back with it.
        assertEquals(listOf("Old live"), stored(p.id).map { it.name })
        assertNotNull(errorOf(p))
    }

    @Test
    fun `cancellation propagates and is not recorded as an import error`() = runBlocking {
        val p = playlist()
        db.catalogDao().insertStreams(
            listOf(
                Stream(
                    playlistId = p.id,
                    kind = StreamKind.LIVE,
                    uid = "http://old/1.ts",
                    name = "Old channel",
                    streamUrl = "http://old/1.ts",
                ),
            ),
        )
        // Cancellation reaches the importer the same way a cancelled coroutine
        // does: as a CancellationException thrown from the download.
        val cancelling = OkHttpClient.Builder()
            .addInterceptor { chain ->
                if (chain.request().url.encodedPath == "/list.m3u") {
                    throw CancellationException("cancelled")
                }
                chain.proceed(chain.request())
            }
            .build()

        try {
            importerWith(cancelling).refresh(p)
            fail("cancellation must propagate")
        } catch (expected: CancellationException) {
            // expected
        }

        assertEquals(listOf("Old channel"), stored(p.id).map { it.name })
        assertNull(errorOf(p))
    }

    @Test
    fun `a duplicate uid imports once`() = runBlocking {
        val p = playlist()
        enqueue(
            m3u(
                extInf("First", "http://host/1.ts"),
                extInf("First again", "http://host/1.ts"),
            ),
        )

        val result = importer.refresh(p)

        assertEquals(1, result.live)
        assertEquals(listOf("First"), stored(p.id).map { it.name })
    }

    @Test
    fun `groups become categories and a refresh reuses them`() = runBlocking {
        val p = playlist()
        val fixture = m3u(
            extInf("One", "http://host/1.ts", group = "Sports"),
            extInf("Two", "http://host/2.ts", group = "Sports"),
            extInf("Three", "http://host/3.ts", group = "News"),
        )
        enqueue(fixture)

        importer.refresh(p)

        val categories = db.catalogDao().observeCategories(StreamKind.LIVE, p.id).first()
        assertEquals(listOf("Sports", "News"), categories.map { it.name })
        val categoryName = categories.associate { it.id to it.name }
        assertEquals(
            listOf("Sports", "Sports", "News"),
            stored(p.id).sortedBy { it.sortIndex }.map { categoryName[it.categoryId] },
        )

        enqueue(fixture)
        importer.refresh(p)

        // The second import finds the same categories instead of duplicating them.
        assertEquals(
            categories.map { it.id },
            db.catalogDao().observeCategories(StreamKind.LIVE, p.id).first().map { it.id },
        )
        assertEquals(3, stored(p.id).size)
    }

    @Test
    fun `a refresh updates provider columns and preserves user columns`() = runBlocking {
        val p = playlist()
        enqueue(m3u(extInf("Provider one", "http://host/1.ts", group = "Sports")))
        importer.refresh(p)
        val original = stored(p.id).single()
        val customized = original.copy(
            hidden = true,
            customName = "My channel",
            manualNumber = 10,
            tag = "favourites",
            epgOffsetMinutes = 5,
            audioLanguage = "es",
            subtitleLanguage = "en",
            showOnTvHome = true,
            customLogoPath = "file:///logo.png",
            forceSoftwareDecoder = true,
            subtitleUri = "content://subtitles/1",
        )
        db.catalogDao().updateStreams(listOf(customized))

        enqueue(m3u(extInf("Provider two", "http://host/1.ts", group = "Sports")))
        importer.refresh(p)

        val refreshed = db.catalogDao().streamById(original.id)
        assertNotNull(refreshed)
        // The provider owns the name; the viewer owns everything else.
        assertEquals("Provider two", refreshed?.name)
        assertEquals(customized.hidden, refreshed?.hidden)
        assertEquals(customized.customName, refreshed?.customName)
        assertEquals(customized.manualNumber, refreshed?.manualNumber)
        assertEquals(customized.tag, refreshed?.tag)
        assertEquals(customized.epgOffsetMinutes, refreshed?.epgOffsetMinutes)
        assertEquals(customized.audioLanguage, refreshed?.audioLanguage)
        assertEquals(customized.subtitleLanguage, refreshed?.subtitleLanguage)
        assertEquals(customized.showOnTvHome, refreshed?.showOnTvHome)
        assertEquals(customized.customLogoPath, refreshed?.customLogoPath)
        assertEquals(customized.forceSoftwareDecoder, refreshed?.forceSoftwareDecoder)
        assertEquals(customized.subtitleUri, refreshed?.subtitleUri)
    }

    @Test
    fun `a manual guide mapping wins over the provider epg key`() = runBlocking {
        val p = playlist()
        enqueue(
            m3u(
                "#EXTINF:-1 tvg-id=\"provider.id\",Provider channel\nhttp://host/1.ts",
            ),
        )

        importer.refresh(p)

        val stream = stored(p.id).single()
        db.epgOverrideDao().upsert(
            com.iptvplayer.core.data.model.EpgOverride(
                playlistId = p.id,
                uid = stream.uid,
                epgKey = "manual.id",
            ),
        )
        enqueue(
            m3u(
                "#EXTINF:-1 tvg-id=\"provider.id\",Provider channel\nhttp://host/1.ts",
            ),
        )
        importer.refresh(p)

        assertEquals("manual.id", db.catalogDao().streamById(stream.id)?.epgKey)
    }

    @Test
    fun `xtream import stages all kinds with their categories`() = runBlocking {
        val p = playlist(
            type = PlaylistType.XTREAM,
            url = server.url("/").toString().trimEnd('/'),
            username = "user",
            password = "pass",
        )
        enqueue(
            """
            {"user_info":{"auth":1,"status":"Active","username":"user",
             "allowed_output_formats":["ts"]},"server_info":{"timezone":"UTC"}}
            """.trimIndent(),
        )
        enqueue("""[{"category_id":"1","category_name":"Sports"}]""")
        enqueue(
            """
            [{"stream_id":1,"name":"Live One","category_id":"1",
              "stream_icon":"http://panel/logo.png","epg_channel_id":"ch1",
              "tv_archive":1,"tv_archive_duration":3}]
            """.trimIndent(),
        )
        enqueue("""[{"category_id":"2","category_name":"Movies"}]""")
        enqueue("""[{"stream_id":2,"name":"Movie One","category_id":"2","container_extension":"mkv"}]""")
        enqueue("""[{"category_id":"3","category_name":"Series"}]""")
        enqueue("""[{"series_id":3,"name":"Series One","category_id":"3"}]""")

        val result = importer.refresh(p)

        assertEquals(1, result.live)
        assertEquals(1, result.movies)
        assertEquals(1, result.series)
        assertEquals(3, result.total)
        val live = stored(p.id, StreamKind.LIVE).single()
        val movie = stored(p.id, StreamKind.MOVIE).single()
        val series = stored(p.id, StreamKind.SERIES).single()
        assertEquals("Live One", live.name)
        assertEquals("ch1", live.epgKey)
        assertEquals(3, live.catchupDays)
        assertEquals("Movie One", movie.name)
        assertEquals(
            "${server.url("/").toString().trimEnd('/')}/movie/user/pass/2.mkv",
            movie.streamUrl,
        )
        assertEquals("Series One", series.name)
        assertEquals("", series.streamUrl)
        val liveCategories = db.catalogDao().observeCategories(StreamKind.LIVE, p.id).first()
        assertEquals(listOf("Sports"), liveCategories.map { it.name })
        assertEquals(liveCategories.single().id, live.categoryId)
        assertEquals("Active", db.playlistDao().byId(p.id)?.accountStatus)
    }

    @Test
    fun `a refresh deletes channels that disappeared from the provider`() = runBlocking {
        val p = playlist()
        enqueue(
            m3u(
                extInf("One", "http://host/1.ts"),
                extInf("Two", "http://host/2.ts"),
            ),
        )
        importer.refresh(p)
        assertEquals(listOf("One", "Two"), stored(p.id).map { it.name })

        enqueue(
            m3u(
                extInf("Two", "http://host/2.ts"),
                extInf("Three", "http://host/3.ts"),
            ),
        )
        importer.refresh(p)

        assertEquals(listOf("Two", "Three"), stored(p.id).map { it.name })
    }

    @Test
    fun `a concurrent reader transaction is not blocked while the playlist download is in flight`() =
        runBlocking {
            val p = playlist()
            db.catalogDao().insertStreams(
                listOf(
                    Stream(
                        playlistId = p.id,
                        kind = StreamKind.LIVE,
                        uid = "http://old/1.ts",
                        name = "Old channel",
                        streamUrl = "http://old/1.ts",
                    ),
                ),
            )
            enqueue(m3u(extInf("New channel", "http://host/1.ts")))
            val requestStarted = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val blocking = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    requestStarted.complete(Unit)
                    runBlocking { release.await() }
                    chain.proceed(chain.request())
                }
                .build()

            val job = launch(Dispatchers.IO) {
                importerWith(blocking).refresh(p)
            }
            try {
                withTimeout(5_000) { requestStarted.await() }
                val started = System.nanoTime()
                val seen = try {
                    withTimeout(1_000) {
                        db.withTransaction {
                            stored(p.id).map { it.name }
                        }
                    }
                } catch (timeout: CancellationException) {
                    fail("the reader waited for the writer lock while the download was in flight")
                }
                val waitedMs = (System.nanoTime() - started) / 1_000_000
                assertEquals(listOf("Old channel"), seen)
                assertTrue("the reader waited ${waitedMs}ms", waitedMs < 500)
            } finally {
                release.complete(Unit)
                job.join()
            }
            assertEquals(listOf("New channel"), stored(p.id).map { it.name })
        }

    private fun installStreamWriteCounters() {
        val database = db.openHelper.writableDatabase
        database.execSQL(
            "CREATE TABLE stream_write_counter (updates INTEGER NOT NULL, inserts INTEGER NOT NULL, deletes INTEGER NOT NULL)",
        )
        database.execSQL("INSERT INTO stream_write_counter VALUES (0, 0, 0)")
        database.execSQL(
            """
            CREATE TRIGGER count_stream_update AFTER UPDATE ON streams
            BEGIN UPDATE stream_write_counter SET updates = updates + 1; END
            """.trimIndent(),
        )
        database.execSQL(
            """
            CREATE TRIGGER count_stream_insert AFTER INSERT ON streams
            BEGIN UPDATE stream_write_counter SET inserts = inserts + 1; END
            """.trimIndent(),
        )
        database.execSQL(
            """
            CREATE TRIGGER count_stream_delete AFTER DELETE ON streams
            BEGIN UPDATE stream_write_counter SET deletes = deletes + 1; END
            """.trimIndent(),
        )
    }

    private fun streamWriteCount(column: String): Int =
        db.openHelper.readableDatabase.query("SELECT $column FROM stream_write_counter").use { cursor ->
            assertTrue(cursor.moveToFirst())
            cursor.getInt(0)
        }

    @Test
    fun `inserting one channel at the top updates O(1) rows`() = runBlocking {
        val p = playlist()
        val count = 2_000
        val base = (0 until count).map { extInf("Channel $it", "http://host/$it.ts") }
        enqueue(m3u(*base.toTypedArray()))
        importer.refresh(p)
        val before = stored(p.id)
        assertEquals(count, before.size)
        assertEquals(List(count) { it * 1024 }, before.map { it.sortIndex })
        assertEquals(List(count) { it * 1024L }, before.map { it.providerOrder })

        installStreamWriteCounters()
        enqueue(m3u(extInf("New top", "http://host/new.ts"), *base.toTypedArray()))
        val result = importer.refresh(p)

        assertEquals(count + 1, result.live)
        assertEquals(0, streamWriteCount("updates"))
        assertEquals(1, streamWriteCount("inserts"))
        assertEquals(0, streamWriteCount("deletes"))
        val after = stored(p.id)
        assertEquals("New top", after.first().name)
        assertEquals(before.map { it.uid }, after.drop(1).map { it.uid })
        assertTrue(after.zipWithNext().all { (left, right) -> left.sortIndex < right.sortIndex })
        assertTrue(after.zipWithNext().all { (left, right) -> left.providerOrder < right.providerOrder })
        assertEquals(before.map { it.providerOrder }, after.drop(1).map { it.providerOrder })
    }

    @Test
    fun `a provider change writes only the changed row`() = runBlocking {
        val p = playlist()
        val base = (0 until 200).map { extInf("Channel $it", "http://host/$it.ts") }
        enqueue(m3u(*base.toTypedArray()))
        importer.refresh(p)

        installStreamWriteCounters()
        val changed = base.toMutableList()
        changed[100] = extInf("Renamed", "http://host/100.ts")
        enqueue(m3u(*changed.toTypedArray()))
        importer.refresh(p)

        assertEquals(1, streamWriteCount("updates"))
        assertEquals(0, streamWriteCount("inserts"))
        assertEquals(0, streamWriteCount("deletes"))
        assertEquals("Renamed", stored(p.id)[100].name)
    }

    @Test
    fun `inserting a channel in the middle keeps provider order even from dense legacy rows`() =
        runBlocking {
            val p = playlist()
            db.catalogDao().insertStreams(
                listOf(
                    Stream(
                        playlistId = p.id,
                        uid = "http://host/1.ts",
                        name = "One",
                        streamUrl = "http://host/1.ts",
                        sortIndex = 0,
                    ),
                    Stream(
                        playlistId = p.id,
                        uid = "http://host/2.ts",
                        name = "Two",
                        streamUrl = "http://host/2.ts",
                        sortIndex = 1,
                    ),
                ),
            )
            enqueue(
                m3u(
                    extInf("One", "http://host/1.ts"),
                    extInf("Middle", "http://host/middle.ts"),
                    extInf("Two", "http://host/2.ts"),
                ),
            )
            importer.refresh(p)

            val rows = stored(p.id)
            assertEquals(listOf("One", "Middle", "Two"), rows.map { it.name })
            assertEquals(listOf(0, 1024, 2048), rows.map { it.sortIndex })
            assertEquals(listOf(0L, 1024L, 2048L), rows.map { it.providerOrder })
            assertTrue(rows.zipWithNext().all { (left, right) -> left.sortIndex < right.sortIndex })
            assertTrue(rows.zipWithNext().all { (left, right) -> left.providerOrder < right.providerOrder })
        }

    @Test
    fun `a refresh clears provider fields the provider stopped sending`() = runBlocking {
        val p = playlist()
        enqueue(
            m3u(
                "#EXTINF:-1 tvg-id=\"provider.id\" tvg-name=\"Guide name\"" +
                    " tvg-logo=\"http://logo/1.png\" tvg-chno=\"7\" catchup=\"default\"" +
                    " catchup-days=\"5\" catchup-source=\"http://catch/1\",Provider\n" +
                    "http://host/1.ts",
            ),
        )
        importer.refresh(p)
        val original = stored(p.id).single()
        db.catalogDao().updateStreams(
            listOf(
                original.copy(
                    hidden = true,
                    customName = "Mine",
                    manualNumber = 3,
                    tag = "fav",
                    showOnTvHome = true,
                ),
            ),
        )

        enqueue(m3u(extInf("Provider", "http://host/1.ts")))
        importer.refresh(p)

        val refreshed = db.catalogDao().streamById(original.id)
        assertNotNull(refreshed)
        assertNull(refreshed?.logoUrl)
        assertNull(refreshed?.epgKey)
        assertNull(refreshed?.tvgName)
        assertNull(refreshed?.channelNumber)
        assertNull(refreshed?.catchupSource)
        assertEquals(0, refreshed?.catchupDays)
        assertNull(refreshed?.catchupType)
        assertEquals(true, refreshed?.hidden)
        assertEquals("Mine", refreshed?.customName)
        assertEquals(3, refreshed?.manualNumber)
        assertEquals("fav", refreshed?.tag)
        assertEquals(true, refreshed?.showOnTvHome)
    }

    @Test
    fun `a provider removed channel is deleted while user columns of survivors survive`() =
        runBlocking {
            val p = playlist()
            enqueue(
                m3u(
                    extInf("One", "http://host/1.ts"),
                    extInf("Two", "http://host/2.ts"),
                    extInf("Three", "http://host/3.ts"),
                ),
            )
            importer.refresh(p)
            val survivor = stored(p.id).first { it.name == "Two" }
            db.catalogDao().updateStreams(
                listOf(
                    survivor.copy(
                        hidden = true,
                        customName = "My two",
                        manualNumber = 2,
                        tag = "keep",
                        epgOffsetMinutes = 15,
                    ),
                ),
            )

            enqueue(
                m3u(
                    extInf("Two", "http://host/2.ts"),
                    extInf("Four", "http://host/4.ts"),
                ),
            )
            importer.refresh(p)

            assertEquals(listOf("Two", "Four"), stored(p.id).map { it.name })
            val refreshed = stored(p.id).first { it.name == "Two" }
            assertEquals(survivor.id, refreshed.id)
            assertEquals("My two", refreshed.customName)
            assertEquals(true, refreshed.hidden)
            assertEquals(2, refreshed.manualNumber)
            assertEquals("keep", refreshed.tag)
            assertEquals(15, refreshed.epgOffsetMinutes)
        }
}
