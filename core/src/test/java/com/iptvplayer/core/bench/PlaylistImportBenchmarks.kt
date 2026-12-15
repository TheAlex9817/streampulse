package com.iptvplayer.core.bench

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import com.iptvplayer.core.data.importer.PlaylistImporter
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.remote.CertificatePolicy
import com.iptvplayer.core.data.remote.HttpDownloads
import com.iptvplayer.core.data.remote.StalkerClient
import com.iptvplayer.core.data.remote.XtreamClient
import java.io.File
import java.nio.file.Files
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
 * End-to-end import of the fixed 20k M3U fixture over loopback HTTP.
 *
 * M7 phase 1 gate: the whole refresh (download + parse + catalogue write) is
 * timed before and after moving the write transaction behind a spool.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaylistImportBenchmarks {

    private fun database(): AppDatabase =
        Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()

    private fun playlistFixture(count: Int): String = buildString {
        append("#EXTM3U url-tvg=\"http://127.0.0.1/guide.xml\"\n")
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

    @Test
    fun `catalog import refresh 20k via HTTP benchmark`() {
        val db = database()
        val context = RuntimeEnvironment.getApplication()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val server = MockWebServer()
        val fixture = playlistFixture(20_000)
        try {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    MockResponse().setBody(fixture)
            }
            server.start()
            val playlistId = runBlocking {
                db.playlistDao().insert(
                    Playlist(
                        name = "bench",
                        type = PlaylistType.M3U,
                        url = server.url("/list.m3u").toString(),
                    ),
                )
            }
            val dir = Files.createTempDirectory("bench-settings").toFile()
            val dataStore = PreferenceDataStoreFactory.create(scope = scope) {
                File(dir, "settings.preferences_pb")
            }
            val client = OkHttpClient()
            val importer = PlaylistImporter(
                context = context,
                db = db,
                downloads = HttpDownloads(client),
                xtreamClient = XtreamClient(client, client),
                stalkerClient = StalkerClient(client),
                settings = SettingsRepository(dataStore),
                certificatePolicy = CertificatePolicy(),
            )
            val playlist = runBlocking { db.playlistDao().byId(playlistId)!! }
            val database = db.openHelper.writableDatabase
            Bench.measure(
                name = "catalog import refresh 20k HTTP",
                runs = 5,
                warmup = 1,
                prepare = {
                    database.execSQL("DELETE FROM streams WHERE playlistId = ?", arrayOf(playlistId))
                    database.execSQL("DELETE FROM categories WHERE playlistId = ?", arrayOf(playlistId))
                    database.execSQL(
                        "UPDATE playlists SET liveCount = 0, movieCount = 0, seriesCount = 0, " +
                            "lastError = NULL, etag = NULL, lastModified = NULL WHERE id = ?",
                        arrayOf(playlistId),
                    )
                },
            ) {
                val result = runBlocking { importer.refresh(playlist) }
                assertEquals(20_000, result.live)
                result
            }
        } finally {
            server.shutdown()
            scope.cancel()
            db.close()
        }
    }
}
