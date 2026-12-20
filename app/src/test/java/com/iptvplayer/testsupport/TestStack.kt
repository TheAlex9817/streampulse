package com.iptvplayer.testsupport

import android.content.Context
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModel
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.room.Room
import com.iptvplayer.core.account.AccountRefresher
import com.iptvplayer.core.data.importer.EpgImporter
import com.iptvplayer.core.data.importer.PlaylistImporter
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.local.dao.CatalogDao
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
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
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * Test-only gate for the next Live home load: while closed, the favourite
 * paging query suspends, which reproduces a permission refresh whose load has
 * not finished yet.
 */
internal class SuspendGate {
    private val open = MutableStateFlow(true)

    fun close() {
        open.value = false
    }

    fun open() {
        open.value = true
    }

    suspend fun await() {
        open.first { it }
    }
}

private class GatedPagingSource(
    private val delegate: PagingSource<Int, Stream>,
    private val gate: SuspendGate,
) : PagingSource<Int, Stream>() {
    override val jumpingSupported: Boolean get() = delegate.jumpingSupported

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Stream> {
        gate.await()
        return delegate.load(params)
    }

    override fun getRefreshKey(state: PagingState<Int, Stream>): Int? = delegate.getRefreshKey(state)
}

/** The real DAO, with the Live home favourite query behind [SuspendGate]. */
private class GatedCatalogDao(
    private val delegate: CatalogDao,
    private val gate: SuspendGate,
) : CatalogDao by delegate {
    override fun pagingSourceFavourites(
        kind: StreamKind,
        playlistId: Long?,
        categoryId: Long?,
        tag: String?,
        radioOnly: Boolean,
        query: String,
        qualitySort: Boolean,
        hideLocked: Boolean,
    ): PagingSource<Int, Stream> = GatedPagingSource(
        delegate.pagingSourceFavourites(
            kind,
            playlistId,
            categoryId,
            tag,
            radioOnly,
            query,
            qualitySort,
            hideLocked,
        ),
        gate,
    )
}

/**
 * Room query executor that can be closed to hold every queued call. A test
 * uses it to suspend an adoption deterministically inside the session switch
 * lock, instead of racing the scheduler.
 */
internal class GatedExecutor : Executor {
    private val delegate = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "test-stack-query").apply { isDaemon = true }
    }
    private val lock = ReentrantLock()
    private val gate = lock.newCondition()
    private var openState = true

    fun close() = lock.withLock { openState = false }

    fun open() = lock.withLock {
        openState = true
        gate.signalAll()
    }

    override fun execute(command: Runnable) {
        delegate.execute {
            lock.withLock { while (!openState) gate.await() }
            command.run()
        }
    }

    fun shutdown() {
        open()
        delegate.shutdown()
    }
}

/**
 * SQL the Live home issues, classified so an experiment can tell a base reload
 * (resume lookup, favourite paging) from an EPG-only tick (upcoming queries).
 * Counted test-side through Room's query callback; no production code changes.
 */
internal class LiveQueryCounts {
    val favouritePages = AtomicInteger()
    val resumeLookups = AtomicInteger()
    val upcomingQueries = AtomicInteger()

    /** CatalogRepository.count: the Live home channel counter. */
    val channelCounts = AtomicInteger()

    /** pagingSource: the Live channel list page. */
    val channelPages = AtomicInteger()

    fun reset() {
        favouritePages.set(0)
        resumeLookups.set(0)
        upcomingQueries.set(0)
        channelCounts.set(0)
        channelPages.set(0)
    }

    fun onQuery(sql: String) {
        if (sql.contains("SELECT COUNT(*) FROM streams s")) channelCounts.incrementAndGet()
        if (sql.contains("SELECT s.* FROM streams s")) channelPages.incrementAndGet()
        when {
            // pagingSourceFavourites: the Live home favourite page.
            sql.contains("FROM favourites f") -> favouritePages.incrementAndGet()
            // CatalogRepository.channel: the resume target lookup.
            sql.contains("FROM streams WHERE id = ") -> resumeLookups.incrementAndGet()
            // EpgRepository.upcoming: per channel programme window.
            sql.contains("FROM epg_programs p") && sql.contains("xmltvChannelId = ") ->
                upcomingQueries.incrementAndGet()
        }
    }

    fun summary(): String =
        "favouritePages=${favouritePages.get()} " +
            "resumeLookups=${resumeLookups.get()} upcomingQueries=${upcomingQueries.get()}"
}

/** Real dependencies over an in-memory Room database, for ViewModel tests. */
internal class TestStack(countQueries: Boolean = false) {
    val context: Context = RuntimeEnvironment.getApplication()
    val queryExecutor = GatedExecutor()
    /** SQL counters; the callback is only installed when a test opts in. */
    val queryCounts = LiveQueryCounts()
    val db: AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .allowMainThreadQueries()
        .setQueryExecutor(queryExecutor)
        .apply {
            if (countQueries) {
                setQueryCallback(
                    object : androidx.room.RoomDatabase.QueryCallback {
                        override fun onQuery(sqlQuery: String, bindArgs: List<Any?>) =
                            queryCounts.onQuery(sqlQuery)
                    },
                    Executor { it.run() },
                )
            }
        }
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
    val loadGate = SuspendGate()
    val catalogDao: CatalogDao = GatedCatalogDao(db.catalogDao(), loadGate)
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

    private var closed = false

    /**
     * Ends the app-scoped session before its dependencies die. A stop queued
     * behind an in-flight adoption must actually finish and release its player
     * while the database and DataStore are still alive; only then is the
     * session scope cancelled and drained, so no continuation survives into
     * the next test's sandbox.
     */
    fun close() {
        if (closed) return
        closed = true
        var stopped = true
        try {
            val stop = playbackSession.stopTracked()
            stopped = awaitCondition(timeoutMs = 10_000) { stop.isCompleted }
        } finally {
            playbackSession.cancelScopeForTest()
            drainMainLooper()
            db.close()
            queryExecutor.shutdown()
            scope.cancel()
            dir.deleteRecursively()
        }
        check(stopped) {
            "PlaybackSessionController.stop did not complete in 10s during teardown"
        }
    }

    /** Runs queued main-looper work until it stays quiet for a few rounds. */
    private fun drainMainLooper(quietRounds: Int = 3, timeoutMs: Long = 2_000) {
        val looper = shadowOf(Looper.getMainLooper())
        val deadline = System.currentTimeMillis() + timeoutMs
        var quiet = 0
        while (quiet < quietRounds && System.currentTimeMillis() < deadline) {
            quiet = if (looper.isIdle) quiet + 1 else 0
            looper.idle()
            Thread.sleep(10)
        }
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

/**
 * [ParentalGate] has no public re-lock, by design: a parent locks the groups
 * from settings. Tests that must reproduce that session change drop the
 * in-memory unlock directly instead of adding a production API for it.
 */
internal fun ParentalGate.concealCategoriesForTest() {
    val field = ParentalGate::class.java.getDeclaredField("_categoriesUnlocked")
    field.isAccessible = true
    @Suppress("UNCHECKED_CAST")
    (field.get(this) as MutableStateFlow<Boolean>).value = false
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
