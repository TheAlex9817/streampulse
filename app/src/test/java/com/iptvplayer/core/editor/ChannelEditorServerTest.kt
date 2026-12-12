package com.iptvplayer.core.editor

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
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
import com.iptvplayer.core.data.importer.PlaylistImporter
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.repo.FavouriteRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
import com.iptvplayer.core.data.repo.StreamSourceRepository
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The phone editor's HTTP contract: a page of channels, one edit applied, and
 * the token that guards both.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChannelEditorServerTest {

    private lateinit var db: AppDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var catalog: CatalogRepository
    private lateinit var server: ChannelEditorServer
    private var playlistId = 0L
    private var channelId = 0L

    private fun http() = OkHttpClient()

    @Before
    fun setUp() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dir = Files.createTempDirectory("channel-editor").toFile()
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            File(dir, "settings.preferences_pb")
        }
        val settings = SettingsRepository(dataStore)
        val client = http()
        catalog = CatalogRepository(db)
        val importer = PlaylistImporter(
            context = context,
            db = db,
            downloads = HttpDownloads(client),
            xtreamClient = XtreamClient(client, client),
            stalkerClient = StalkerClient(client),
            settings = settings,
            certificatePolicy = CertificatePolicy(),
        )
        server = ChannelEditorServer(
            catalog = catalog,
            playlists = PlaylistRepository(db, importer),
            favourites = FavouriteRepository(db.favouriteDao()),
            sources = StreamSourceRepository(db),
        )
        playlistId = db.playlistDao().insert(
            Playlist(name = "Panel", type = PlaylistType.XTREAM, url = "http://panel"),
        )
        db.catalogDao().insertStreams(
            listOf(
                Stream(
                    playlistId = playlistId,
                    uid = "live:7",
                    name = "News",
                    streamUrl = "http://panel/7.ts",
                ),
            ),
        )
        channelId = db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE).first().id
    }

    @After
    fun tearDown() {
        server.stop()
        scope.cancel()
        db.close()
    }

    private fun request(url: String, method: String = "GET", body: String? = null): Pair<Int, String> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 3_000
        connection.readTimeout = 5_000
        connection.requestMethod = method
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toByteArray()) }
        }
        return try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            code to (stream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "")
        } finally {
            connection.disconnect()
        }
    }

    @Test
    fun `the editor lists the channels and applies an edit`() = runBlocking {
        // Some test machines have no LAN address; the server cannot bind then.
        val url = server.start()
        assumeNotNull(url)

        val (listCode, listBody) = request("${url}api/channels")
        assertEquals(200, listCode)
        assertTrue(listBody.contains("\"News\""))
        assertTrue(listBody.contains("\"total\":1"))

        val (editCode, editBody) = request(
            "${url}api/channel",
            method = "POST",
            body = """{"id":$channelId,"hidden":true,"customName":"Renamed","favourite":true}""",
        )
        assertEquals(200, editCode)
        assertTrue(editBody.contains("\"ok\":true"))

        val edited = catalog.channel(channelId)
        assertNotNull(edited)
        assertEquals(true, edited!!.hidden)
        assertEquals("Renamed", edited.customName)
        assertTrue(db.favouriteDao().isFavourite(playlistId, "live:7"))
    }

    @Test
    fun `a request without the token sees nothing`() {
        val url = server.start()
        assumeNotNull(url)
        val base = url!!.substringBeforeLast('/').substringBeforeLast('/')
        val (code, _) = request("$base/wrong/api/channels")
        assertEquals(404, code)
    }
}
