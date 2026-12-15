package com.iptvplayer.testsupport

import android.content.Context
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModel
import androidx.room.Room
import com.iptvplayer.core.account.AccountRefresher
import com.iptvplayer.core.data.importer.EpgImporter
import com.iptvplayer.core.data.importer.PlaylistImporter
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.prefs.FloatingPrefs
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.remote.CertificatePolicy
import com.iptvplayer.core.data.remote.HttpDownloads
import com.iptvplayer.core.data.remote.StalkerClient
import com.iptvplayer.core.data.remote.UserAgentHolder
import com.iptvplayer.core.data.remote.XtreamClient
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.repo.EpgRepository
import com.iptvplayer.core.data.repo.FavouriteRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
import com.iptvplayer.core.data.repo.ProfileRepository
import com.iptvplayer.core.data.repo.SeriesRepository
import com.iptvplayer.core.data.repo.SettingsActiveProfile
import com.iptvplayer.core.data.repo.StreamSourceRepository
import com.iptvplayer.core.data.repo.StreamStatsRepository
import com.iptvplayer.core.data.repo.WatchHistoryRepository
import com.iptvplayer.core.pip.PipController
import com.iptvplayer.core.playback.PlaybackSessionController
import com.iptvplayer.core.player.IptvPlayerFactory
import com.iptvplayer.core.reminders.ReminderSwitcher
import com.iptvplayer.core.security.ParentalGate
import com.iptvplayer.core.tvhome.TvHomePublisher
import com.iptvplayer.core.work.RecordingManager
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.OkHttpClient
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Real dependencies over an in-memory Room database, for ViewModel tests. */
internal class TestStack {
    val context: Context = RuntimeEnvironment.getApplication()
    val db: AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dir: File = Files.createTempDirectory("test-stack").toFile()
    private val dataStore = PreferenceDataStoreFactory.create(scope = scope) {
        File(dir, "settings.preferences_pb")
    }
    val settings = SettingsRepository(dataStore)
    val client = OkHttpClient()
    val downloads = HttpDownloads(client)
    val xtream = XtreamClient(client, client)
    val stalker = StalkerClient(client)
    val certificatePolicy = CertificatePolicy()
    val userAgentHolder = UserAgentHolder()
    val importer = PlaylistImporter(
        context = context,
        db = db,
        downloads = downloads,
        xtreamClient = xtream,
        stalkerClient = stalker,
        settings = settings,
        certificatePolicy = certificatePolicy,
    )
    val playlists = PlaylistRepository(db, importer)
    val catalog = CatalogRepository(db)
    val epgImporter = EpgImporter(db, downloads, settings)
    val epg = EpgRepository(db, epgImporter)
    val favourites = FavouriteRepository(db.favouriteDao())
    val profiles = ProfileRepository(db.profileDao())
    val reminders = com.iptvplayer.core.data.repo.ReminderRepository(db.reminderDao())
    val series = SeriesRepository(db, xtream)
    val streamSources = StreamSourceRepository(db)
    val streamStats = StreamStatsRepository(db)
    val parentalGate = ParentalGate(settings)
    val tvHome = TvHomePublisher(context, catalog)
    val recording = RecordingManager(context, client, settings)
    val pip = PipController()
    val floatingPrefs = FloatingPrefs(context)
    val playerFactory = IptvPlayerFactory(
        context = context,
        httpClient = client,
        userAgentHolder = userAgentHolder,
        settingsRepository = settings,
        certificatePolicy = certificatePolicy,
    )
    val reminderSwitcher = ReminderSwitcher()
    val accountRefresher = AccountRefresher(playlists, xtream)
    val history = WatchHistoryRepository(
        db.watchHistoryDao(),
        SettingsActiveProfile(settings, profiles),
    )
    val playbackSession = PlaybackSessionController(
        context = context,
        playerFactory = playerFactory,
        settings = settings,
        catalog = catalog,
        epg = epg,
        series = series,
        playlists = playlists,
        recording = recording,
        pipController = pip,
        history = history,
        streamSources = streamSources,
        streamStats = streamStats,
        accountRefresher = accountRefresher,
    )

    fun close() {
        playbackSession.stop()
        shadowOf(Looper.getMainLooper()).idle()
        scope.cancel()
        db.close()
        dir.deleteRecursively()
    }
}

internal fun awaitCondition(timeoutMs: Long = 5_000, condition: () -> Boolean): Boolean {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (!condition()) {
        if (System.currentTimeMillis() >= deadline) return false
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(10)
    }
    return true
}

internal fun ViewModel.callOnClearedForTest() {
    var type: Class<*>? = javaClass
    while (type != null) {
        val method = type.declaredMethods.firstOrNull {
            it.name == "onCleared" && it.parameterCount == 0
        }
        if (method != null) {
            method.isAccessible = true
            method.invoke(this)
            return
        }
        type = type.superclass
    }
}
