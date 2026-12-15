package com.iptvplayer.core.data.backup

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import com.iptvplayer.core.data.importer.EpgImporter
import com.iptvplayer.core.data.importer.PlaylistImporter
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Profile
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.model.WatchHistory
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.remote.CertificatePolicy
import com.iptvplayer.core.data.remote.HttpDownloads
import com.iptvplayer.core.data.remote.StalkerClient
import com.iptvplayer.core.data.remote.XtreamClient
import com.iptvplayer.core.data.repo.FavouriteRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
import com.iptvplayer.core.data.repo.ProfileRepository
import com.iptvplayer.core.data.repo.ReminderRepository
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Restore must not destroy device-only data that the backup never carried, and
 * a failed profile/playlist replacement must leave the database as it was.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupRestoreTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var profileRepository: ProfileRepository
    private lateinit var backup: BackupManager

    @Before
    fun setUp() = runBlocking {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dir = Files.createTempDirectory("backup-restore").toFile()
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            File(dir, "settings.preferences_pb")
        }
        val settings = SettingsRepository(dataStore)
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
        val playlists = PlaylistRepository(db, importer)
        profileRepository = ProfileRepository(db.profileDao())
        backup = BackupManager(
            playlists = playlists,
            favourites = FavouriteRepository(db.favouriteDao()),
            reminders = ReminderRepository(db.reminderDao()),
            profiles = profileRepository,
            settings = settings,
            db = db,
        )
        // The EPG importer is not needed for these restores, but keep the stack
        // honest about the database and settings it shares.
        EpgImporter(db, downloads, settings)
        Unit
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    @Test
    fun `a settings-only restore keeps the device watch history`() = runBlocking {
        val profileId = db.profileDao().insert(Profile(name = "Old"))
        db.watchHistoryDao().upsert(
            WatchHistory(
                profileId = profileId,
                key = "stream:1",
                playlistId = 1,
                kind = StreamKind.MOVIE,
                title = "Movie",
                positionMs = 60_000,
                durationMs = 120_000,
            ),
        )

        backup.import("""{"version":1}""")

        assertNotNull(
            "watch history is device-only and must survive a backup without profiles",
            db.watchHistoryDao().byKey(profileId, "stream:1"),
        )
    }

    @Test
    fun `backup keeps no guide generation and deleting a playlist drops its pointer`() =
        runBlocking {
            val playlistId = db.playlistDao().insert(
                Playlist(name = "p", type = PlaylistType.M3U, url = "http://host/list.m3u"),
            )
            db.epgDao().insertPrograms(
                listOf(
                    EpgProgram(
                        playlistId = playlistId,
                        xmltvChannelId = "ch1",
                        title = "Guide",
                        startUtc = 0,
                        endUtc = 1_000,
                    ),
                ),
            )

            val exported = backup.export()

            assertTrue("guide generations are device data, not backup data", !exported.contains("generation"))

            db.playlistDao().deleteById(playlistId)

            db.openHelper.readableDatabase
                .query("SELECT COUNT(*) FROM epg_active_generation WHERE playlistId = ?", arrayOf(playlistId))
                .use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals(0, cursor.getInt(0))
                }
            db.openHelper.readableDatabase
                .query("SELECT COUNT(*) FROM epg_programs WHERE playlistId = ?", arrayOf(playlistId))
                .use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals(0, cursor.getInt(0))
                }
        }

    @Test
    fun `a restore that fails while replacing profiles leaves the old profile list`() = runBlocking {
        db.profileDao().insert(Profile(name = "Old"))
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_profile_delete BEFORE DELETE ON profiles " +
                "BEGIN SELECT RAISE(ABORT, 'delete blocked'); END",
        )

        val error = runCatching {
            backup.import("""{"version":1,"profiles":[{"name":"Restored"}]}""")
        }.exceptionOrNull()

        assertNotNull("the trigger should abort the restore", error)
        val names = profileRepository.observeAll().first().map { it.name }
        assertTrue("partial restore left extra profiles: $names", names == listOf("Old"))
    }
}
