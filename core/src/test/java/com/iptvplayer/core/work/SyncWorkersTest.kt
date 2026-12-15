package com.iptvplayer.core.work

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.work.Data
import androidx.work.ListenableWorker
import com.iptvplayer.core.data.importer.PlaylistImporter
import com.iptvplayer.core.data.importer.xmltvGuide
import com.iptvplayer.core.data.importer.xmltvProgramme
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.remote.CertificatePolicy
import com.iptvplayer.core.data.remote.HttpDownloads
import com.iptvplayer.core.data.remote.StalkerClient
import com.iptvplayer.core.data.remote.XtreamClient
import com.iptvplayer.core.data.repo.EpgRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
import java.io.File
import java.nio.file.Files
import java.util.Collections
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Background sync decisions: which playlists are attempted, when a retry is
 * earned, and whether an explicit refresh reaches disabled playlists.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncWorkersTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var settings: SettingsRepository
    private lateinit var playlists: PlaylistRepository
    private lateinit var epg: EpgRepository
    private lateinit var server: MockWebServer
    private val requested = Collections.synchronizedList(ArrayList<String>())

    private val m3u = """
        #EXTM3U
        #EXTINF:-1,One
        http://stream.example/1.ts
    """.trimIndent()

    private fun xmltv(): String {
        val now = System.currentTimeMillis()
        return xmltvGuide(
            xmltvProgramme("one.news", "News", now - 600_000, now + 600_000),
        )
    }

    @Before
    fun setUp() = runBlocking {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dir = Files.createTempDirectory("sync-workers").toFile()
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            File(dir, "settings.preferences_pb")
        }
        settings = SettingsRepository(dataStore)
        val client = OkHttpClient()
        val downloads = HttpDownloads(client)
        val importer = PlaylistImporter(
            context = context,
            db = db,
            downloads = downloads,
            xtreamClient = XtreamClient(client, client),
            stalkerClient = StalkerClient(client),
            settings = settings,
            certificatePolicy = CertificatePolicy(),
        )
        playlists = PlaylistRepository(db, importer)
        val epgImporter = com.iptvplayer.core.data.importer.EpgImporter(db, downloads, settings)
        epg = EpgRepository(db, epgImporter)
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
        scope.cancel()
        db.close()
    }

    private fun serve(handler: (String) -> MockResponse) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                requested += path
                return handler(path)
            }
        }
    }

    private suspend fun insertPlaylist(
        path: String,
        epgPath: String? = null,
        enabled: Boolean = true,
    ): Long = db.playlistDao().insert(
        Playlist(
            name = path,
            type = PlaylistType.M3U,
            url = server.url(path).toString(),
            epgUrl = epgPath?.let { server.url(it).toString() },
            enabled = enabled,
        ),
    )

    @Test
    fun `all failing enabled playlists retry even when a disabled one exists`() = runBlocking {
        settings.setEpgSync(false)
        val enabledId = insertPlaylist("/enabled.m3u")
        insertPlaylist("/disabled.m3u", enabled = false)
        serve { MockResponse().setResponseCode(500) }

        val worker = RefreshPlaylistsWorker(
            context,
            testWorkerParameters(),
            playlists,
            epg,
            settings,
        )
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.retry(), result)
        assertTrue(requested.contains("/enabled.m3u"))
        assertFalse("disabled playlists are not part of the periodic refresh", requested.contains("/disabled.m3u"))
        assertTrue(enabledId > 0)
    }

    @Test
    fun `a guide sync failure counts towards the worker retry`() = runBlocking {
        settings.setEpgSync(true)
        insertPlaylist("/list.m3u", epgPath = "/epg.xml")
        serve { path ->
            when (path) {
                "/list.m3u" -> MockResponse().setBody(m3u)
                "/epg.xml" -> MockResponse().setResponseCode(500)
                else -> MockResponse().setResponseCode(404)
            }
        }

        val worker = RefreshPlaylistsWorker(
            context,
            testWorkerParameters(),
            playlists,
            epg,
            settings,
        )
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.retry(), result)
        assertTrue(requested.contains("/epg.xml"))
    }

    @Test
    fun `an on-demand refresh syncs the guide of a disabled playlist`() = runBlocking {
        settings.setEpgSync(false)
        val id = insertPlaylist("/list.m3u", epgPath = "/epg.xml", enabled = false)
        serve { path ->
            when (path) {
                "/list.m3u" -> MockResponse().setBody(m3u)
                "/epg.xml" -> MockResponse().setBody(xmltv())
                else -> MockResponse().setResponseCode(404)
            }
        }
        val input = Data.Builder()
            .putLong(RefreshPlaylistsWorker.KEY_PLAYLIST_ID, id)
            .putBoolean(RefreshPlaylistsWorker.KEY_ON_DEMAND, true)
            .build()
        val worker = RefreshPlaylistsWorker(
            context,
            testWorkerParameters(input),
            playlists,
            epg,
            settings,
        )

        worker.doWork()

        assertTrue("explicit refresh must sync the guide even when disabled", db.epgDao().programCount(id) > 0)
    }

    @Test
    fun `an on-demand guide sync reaches a disabled playlist`() = runBlocking {
        settings.setEpgSync(false)
        val id = insertPlaylist("/list.m3u", epgPath = "/epg.xml", enabled = false)
        serve { path ->
            when (path) {
                "/epg.xml" -> MockResponse().setBody(xmltv())
                else -> MockResponse().setResponseCode(404)
            }
        }
        val input = Data.Builder()
            .putLong(EpgSyncWorker.KEY_PLAYLIST_ID, id)
            .putBoolean(EpgSyncWorker.KEY_ON_DEMAND, true)
            .build()
        val worker = EpgSyncWorker(
            context,
            testWorkerParameters(input),
            playlists,
            epg,
            settings,
        )

        worker.doWork()

        assertTrue("explicit guide sync must reach a disabled playlist", db.epgDao().programCount(id) > 0)
    }
}
