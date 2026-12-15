package com.iptvplayer.core.data.importer

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.remote.HttpDownloads
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Multi-source guide syncs: a partial failure must not smuggle rows in, a 304
 * primary must not be wiped by an extra source, validators follow the swap and
 * duplicate rows cannot roll the guide back.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EpgImporterTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var settings: SettingsRepository
    private lateinit var importer: EpgImporter
    private lateinit var server: MockWebServer
    private val now = System.currentTimeMillis()
    private val start = now - 600_000
    private val end = now + 600_000

    @Before
    fun setUp() = runBlocking {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dir = Files.createTempDirectory("epg-importer").toFile()
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            File(dir, "settings.preferences_pb")
        }
        settings = SettingsRepository(dataStore)
        importer = EpgImporter(db, HttpDownloads(OkHttpClient()), settings)
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
        scope.cancel()
        db.close()
    }

    private suspend fun playlist(
        primary: String,
        extra: String? = null,
        etag: String? = null,
    ): Playlist {
        val p = Playlist(
            name = "guide",
            type = PlaylistType.M3U,
            url = server.url("/list.m3u").toString(),
            epgUrl = server.url(primary).toString(),
            epgUrls = extra?.let { server.url(it).toString() },
            epgEtag = etag,
        )
        val id = db.playlistDao().insert(p)
        return p.copy(id = id)
    }

    private fun titles(): List<String> =
        db.openHelper.readableDatabase
            .query("SELECT title FROM epg_programs ORDER BY startUtc, title")
            .use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(cursor.getString(0))
                }
            }

    private fun importerWith(client: OkHttpClient) = EpgImporter(db, HttpDownloads(client), settings)

    private fun stagedRows(): Int =
        db.openHelper.readableDatabase
            .query("SELECT COUNT(*) FROM epg_staging")
            .use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }

    private fun oldProgramme(
        playlistId: Long,
        title: String,
        channel: String = "old.chan",
        startUtc: Long = start,
        endUtc: Long = end,
    ): EpgProgram = EpgProgram(
        playlistId = playlistId,
        xmltvChannelId = channel,
        title = title,
        startUtc = startUtc,
        endUtc = endUtc,
    )

    private fun largeGuide(channel: String, count: Int): String = xmltvGuide(
        *Array(count) { index ->
            val slot = start + index * 1_000L
            xmltvProgramme(channel, "$channel-$index", slot, slot + 900L)
        },
    )

    @Test
    fun `both guide sources land in the stored guide`() = runBlocking {
        val p = playlist("/primary.xml", "/extra.xml")
        server.enqueue(MockResponse().setBody(xmltvGuide(xmltvProgramme("a", "Primary", start, end))))
        server.enqueue(MockResponse().setBody(xmltvGuide(xmltvProgramme("b", "Extra", start, end))))

        importer.sync(p)

        assertEquals(setOf("Primary", "Extra"), titles().toSet())
    }

    @Test
    fun `a 304 primary keeps its guide when an extra source loads`() = runBlocking {
        val p = playlist("/primary.xml", "/extra.xml", etag = "v1")
        db.epgDao().insertPrograms(listOf(oldProgramme(p.id, "Old Primary")))
        server.enqueue(MockResponse().setResponseCode(304))
        server.enqueue(MockResponse().setBody(xmltvGuide(xmltvProgramme("b", "Extra", start, end))))

        importer.sync(p)

        assertEquals(setOf("Old Primary", "Extra"), titles().toSet())
        assertEquals("v1", db.playlistDao().byId(p.id)?.epgEtag)
    }

    @Test
    fun `rows parsed from a failed source are not swapped in`() = runBlocking {
        val p = playlist("/primary.xml", "/extra.xml")
        val broken = xmltvGuide(
            xmltvProgramme("a", "Partial A", start, end),
        ) + "<broken"
        server.enqueue(MockResponse().setBody(broken))
        server.enqueue(MockResponse().setBody(xmltvGuide(xmltvProgramme("b", "Extra B", start, end))))

        importer.sync(p)

        assertEquals(setOf("Extra B"), titles().toSet())
    }

    @Test
    fun `a guide that was not swapped keeps the previous validator`() = runBlocking {
        val p = playlist("/primary.xml", etag = "old-etag")
        db.epgDao().insertPrograms(listOf(oldProgramme(p.id, "Old Guide")))
        server.enqueue(
            MockResponse()
                .setBody("<tv></tv>")
                .addHeader("ETag", "new-etag"),
        )

        importer.sync(p)

        assertEquals("old-etag", db.playlistDao().byId(p.id)?.epgEtag)
        assertEquals(listOf("Old Guide"), titles())
    }

    @Test
    fun `duplicate programme keys do not roll back the swap`() = runBlocking {
        val p = playlist("/primary.xml")
        db.epgDao().insertPrograms(listOf(oldProgramme(p.id, "Old Guide", channel = "dup.chan")))
        val duplicate = xmltvGuide(
            xmltvProgramme("dup.chan", "First", start, end),
            xmltvProgramme("dup.chan", "Second", start, end),
        )
        server.enqueue(MockResponse().setBody(duplicate))

        importer.sync(p)

        assertEquals(listOf("Second"), titles())
    }

    @Test
    fun `a finished sync swaps the stored window`() = runBlocking {
        val p = playlist("/primary.xml")
        db.epgDao().insertPrograms(listOf(oldProgramme(p.id, "Old Guide", channel = "a")))
        server.enqueue(MockResponse().setBody(xmltvGuide(xmltvProgramme("a", "New Guide", start, end))))

        val result = importer.sync(p)

        assertEquals(listOf("New Guide"), titles())
        assertEquals(1, result.channels)
    }

    @Test
    fun `a cancelled sync leaves the stored guide and clears staging`() = runBlocking {
        val p = playlist("/primary.xml")
        db.epgDao().insertPrograms(listOf(oldProgramme(p.id, "Old Guide")))
        val cancelling = OkHttpClient.Builder()
            .addInterceptor { chain ->
                if (chain.request().url.encodedPath == "/primary.xml") {
                    throw CancellationException("cancelled")
                }
                chain.proceed(chain.request())
            }
            .build()

        try {
            importerWith(cancelling).sync(p)
            throw AssertionError("cancellation must propagate")
        } catch (expected: CancellationException) {
            // expected
        }

        assertEquals(listOf("Old Guide"), titles())
        assertEquals(0, stagedRows())
    }

    @Test
    fun `a sync replaces only the channels present in the new guide`() = runBlocking {
        val p = playlist("/primary.xml")
        db.epgDao().insertPrograms(
            listOf(
                oldProgramme(p.id, "Unpaired Old Guide", channel = "old.chan"),
                oldProgramme(p.id, "Old A", channel = "a"),
            ),
        )
        server.enqueue(MockResponse().setBody(xmltvGuide(xmltvProgramme("a", "New A", start, end))))

        importer.sync(p)

        assertEquals(setOf("Unpaired Old Guide", "New A"), titles().toSet())
    }

    @Test
    fun `prune stays scoped to the synced playlist`() = runBlocking {
        val p = playlist("/primary.xml")
        val otherId = db.playlistDao().insert(
            Playlist(
                name = "other",
                type = PlaylistType.M3U,
                url = server.url("/other.m3u").toString(),
            ),
        )
        db.epgDao().insertPrograms(
            listOf(
                oldProgramme(
                    otherId,
                    "Other Playlist History",
                    startUtc = now - 1000L * 86_400_000L,
                    endUtc = now - 999L * 86_400_000L,
                ),
            ),
        )
        server.enqueue(MockResponse().setBody(xmltvGuide(xmltvProgramme("a", "New A", start, end))))

        importer.sync(p)

        assertEquals(setOf("Other Playlist History", "New A"), titles().toSet())
    }

    @Test
    fun `a source that fails after staging a batch leaves the previous guide`() = runBlocking {
        val p = playlist("/primary.xml")
        db.epgDao().insertPrograms(listOf(oldProgramme(p.id, "Old Guide")))
        val broken = largeGuide("bulk.chan", 1_300) + "<broken"
        server.enqueue(MockResponse().setBody(broken))

        try {
            importer.sync(p)
            throw AssertionError("the broken source must fail the sync")
        } catch (expected: java.io.IOException) {
            // expected
        }

        assertEquals(listOf("Old Guide"), titles())
        assertEquals(0, stagedRows())
    }

    @Test
    fun `cancellation after the first source was staged keeps the previous guide`() = runBlocking {
        val p = playlist("/primary.xml", "/extra.xml")
        db.epgDao().insertPrograms(listOf(oldProgramme(p.id, "Old Guide")))
        server.enqueue(MockResponse().setBody(largeGuide("bulk.chan", 1_300)))
        val cancelling = OkHttpClient.Builder()
            .addInterceptor { chain ->
                if (chain.request().url.encodedPath == "/extra.xml") {
                    throw CancellationException("cancelled")
                }
                chain.proceed(chain.request())
            }
            .build()

        try {
            importerWith(cancelling).sync(p)
            throw AssertionError("cancellation must propagate")
        } catch (expected: CancellationException) {
            // expected
        }

        assertEquals(listOf("Old Guide"), titles())
        assertEquals(0, stagedRows())
    }
}
