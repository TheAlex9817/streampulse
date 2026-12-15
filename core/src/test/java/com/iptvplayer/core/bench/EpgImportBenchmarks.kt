package com.iptvplayer.core.bench

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import com.iptvplayer.core.data.importer.EpgImporter
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.local.EpgStaging
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.remote.HttpDownloads
import java.io.File
import java.lang.management.ManagementFactory
import java.lang.management.MemoryType
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * M7 phase 3 gate: parse+stage versus channel-scoped activation, plus the peak
 * heap footprint of a 200k-programme guide sync. Run with:
 * `./gradlew :core:testDebugUnitTest --offline --tests '*EpgImportBenchmarks*' -i`
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EpgImportBenchmarks {

    private val timeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z").withZone(ZoneOffset.UTC)

    private fun database(): AppDatabase =
        Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()

    private fun guideXml(channels: Int, slots: Int, slotMs: Long, firstStart: Long): String = buildString {
        append("<tv>")
        val stamp = { ms: Long -> timeFormatter.format(Instant.ofEpochMilli(ms)) }
        for (channel in 0 until channels) {
            append("<channel id=\"ch").append(channel).append("\"/>")
        }
        for (slot in 0 until slots) {
            val start = firstStart + slot * slotMs
            val stop = start + slotMs
            for (channel in 0 until channels) {
                append("<programme start=\"").append(stamp(start))
                append("\" stop=\"").append(stamp(stop))
                append("\" channel=\"ch").append(channel).append("\">")
                append("<title>Programme ").append(channel).append('-').append(slot).append("</title>")
                append("</programme>")
            }
        }
        append("</tv>")
    }

    @Test
    fun `epg sync 20k xmltv end to end benchmark`() {
        val db = database()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val server = MockWebServer()
        val now = System.currentTimeMillis()
        val fixture = guideXml(channels = 200, slots = 100, slotMs = 30 * 60_000L, firstStart = now + 60_000)
        try {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    MockResponse().setBody(fixture)
            }
            server.start()
            val dir = Files.createTempDirectory("epg-bench-settings").toFile()
            val dataStore = PreferenceDataStoreFactory.create(scope = scope) {
                File(dir, "settings.preferences_pb")
            }
            val playlistId = runBlocking {
                db.playlistDao().insert(
                    Playlist(
                        name = "bench",
                        type = PlaylistType.M3U,
                        url = server.url("/list.m3u").toString(),
                        epgUrl = server.url("/guide.xml").toString(),
                    ),
                )
            }
            val importer = EpgImporter(
                db = db,
                downloads = HttpDownloads(OkHttpClient()),
                settings = SettingsRepository(dataStore),
            )
            val playlist = runBlocking { db.playlistDao().byId(playlistId)!! }
            val database = db.openHelper.writableDatabase
            Bench.measure(
                name = "epg sync 20k xmltv HTTP",
                runs = 5,
                warmup = 1,
                prepare = {
                    database.execSQL("DELETE FROM epg_programs WHERE playlistId = ?", arrayOf(playlistId))
                    database.execSQL("DELETE FROM epg_staging WHERE playlistId = ?", arrayOf(playlistId))
                    database.execSQL(
                        "UPDATE playlists SET epgProgramCount = 0, epgEtag = NULL, epgLastModified = NULL WHERE id = ?",
                        arrayOf(playlistId),
                    )
                },
            ) {
                val result = runBlocking { importer.sync(playlist) }
                assertEquals(20_000, result.programmes)
                result
            }
        } finally {
            server.shutdown()
            scope.cancel()
            db.close()
        }
    }

    private fun programmeFixture(playlistId: Long): List<EpgProgram> = buildList {
        val base = (System.currentTimeMillis() / 60_000L) * 60_000L + 60_000L
        val step = 30 * 60_000L
        for (slot in 0 until 100) {
            val start = base + slot * step
            for (channel in 0 until 200) {
                add(
                    EpgProgram(
                        playlistId = playlistId,
                        xmltvChannelId = "ch$channel",
                        title = "Programme $channel-$slot",
                        description = "Synthetic programme for the activation benchmark",
                        startUtc = start,
                        endUtc = start + step,
                    ),
                )
            }
        }
    }

    @Test
    fun `epg activate 20k channel scoped benchmark`() {
        val db = database()
        try {
            val playlistId = runBlocking {
                db.playlistDao().insert(
                    Playlist(name = "bench", type = PlaylistType.M3U, url = "http://host/list.m3u"),
                )
            }
            val seeded = programmeFixture(playlistId)
            val windowStart = seeded.minOf { it.startUtc }
            val windowEnd = seeded.maxOf { it.endUtc }
            val staging = EpgStaging(db)
            val batches = seeded.chunked(1_000)
            Bench.measure(
                name = "epg activate 20k channel-scoped",
                runs = 5,
                warmup = 1,
                prepare = {
                    runBlocking {
                        staging.clear(playlistId)
                        batches.forEach { staging.append(it) }
                    }
                },
            ) {
                runBlocking { staging.swap(playlistId, windowStart, windowEnd) }
            }
            val stored = runBlocking { db.epgDao().programCount(playlistId) }
            assertEquals(20_000, stored)
        } finally {
            db.close()
        }
    }

    @Test
    fun `epg sync 200k programme peak heap`() {
        val db = database()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val server = MockWebServer()
        val now = System.currentTimeMillis()
        // 250 channels x 800 five-minute slots = 200k programmes inside the default 72h window.
        val fixture = guideXml(channels = 250, slots = 800, slotMs = 5 * 60_000L, firstStart = now + 60_000)
        val pools = ManagementFactory.getMemoryPoolMXBeans()
            .filter { it.type == MemoryType.HEAP && it.isValid }
        try {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    MockResponse().setBody(fixture)
            }
            server.start()
            val dir = Files.createTempDirectory("epg-heap-settings").toFile()
            val dataStore = PreferenceDataStoreFactory.create(scope = scope) {
                File(dir, "settings.preferences_pb")
            }
            val playlistId = runBlocking {
                db.playlistDao().insert(
                    Playlist(
                        name = "heap",
                        type = PlaylistType.M3U,
                        url = server.url("/list.m3u").toString(),
                        epgUrl = server.url("/guide.xml").toString(),
                    ),
                )
            }
            val importer = EpgImporter(
                db = db,
                downloads = HttpDownloads(OkHttpClient()),
                settings = SettingsRepository(dataStore),
            )
            val playlist = runBlocking { db.playlistDao().byId(playlistId)!! }
            pools.forEach { it.resetPeakUsage() }
            val before = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
            val result = runBlocking { importer.sync(playlist) }
            val after = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
            val peak = pools.sumOf { it.peakUsage.used }
            val stored = runBlocking { db.epgDao().programCount(playlistId) }
            assertEquals(200_000, result.programmes)
            assertEquals(200_000, stored)
            println(
                String.format(
                    Locale.ROOT,
                    "BENCH %-38s programmes=%d heapBefore=%dMB heapAfter=%dMB poolPeakSum=%dMB",
                    "epg sync 200k peak heap",
                    result.programmes,
                    before / (1024 * 1024),
                    after / (1024 * 1024),
                    peak / (1024 * 1024),
                ),
            )
        } finally {
            server.shutdown()
            scope.cancel()
            db.close()
        }
    }
}
