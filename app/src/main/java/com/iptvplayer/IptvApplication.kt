package com.iptvplayer

import com.iptvplayer.core.common.bestEffort
import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.request.crossfade
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okhttp3.OkHttpClient
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.remote.CertificatePolicy
import com.iptvplayer.core.data.remote.UserAgentHolder
import com.iptvplayer.core.data.repo.RecordingScheduleRepository
import com.iptvplayer.core.di.ApplicationScope
import com.iptvplayer.core.tvhome.TvHomePublisher
import com.iptvplayer.core.work.ReminderWorker
import com.iptvplayer.core.work.SyncScheduler
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class IptvApplication : Application(), Configuration.Provider, SingletonImageLoader.Factory {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var httpClient: OkHttpClient

    @Inject
    lateinit var settings: SettingsRepository

    @Inject
    lateinit var userAgentHolder: UserAgentHolder

    @Inject
    lateinit var certificatePolicy: CertificatePolicy

    @Inject
    lateinit var syncScheduler: SyncScheduler

    @Inject
    lateinit var recordingSchedule: RecordingScheduleRepository

    @Inject
    lateinit var tvHomePublisher: TvHomePublisher

    @Inject
    lateinit var remoteControl: com.iptvplayer.core.remote.RemoteControlManager

    /** App-scoped playback owner; the background service drives this session. */
    @Inject
    lateinit var playbackSession: com.iptvplayer.core.playback.PlaybackSessionController

    @Inject
    @ApplicationScope
    lateinit var appScope: CoroutineScope

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        // Off by default; follows the Settings switch and survives restarts.
        remoteControl.start()

        // The User-Agent has to be readable without suspending: the network
        // interceptors and the player data source ask for it on every request.
        appScope.launch {
            settings.settings
                .map { it.userAgent }
                .distinctUntilChanged()
                .collectLatest { userAgentHolder.set(it) }
        }

        // The certificate policy is read on every handshake, and it has to be
        // right before the first connection: the worker that refreshes the
        // playlists talks to the panels without any screen being open.
        appScope.launch {
            settings.settings
                .map { it.trustUnknownCertificates }
                .distinctUntilChanged()
                .collectLatest { certificatePolicy.set(it) }
        }

        // Reminders: the notification channel is a cheap system call, and the
        // channel has to exist before a reminder can fire.
        ReminderWorker.createChannel(this)

        // Public channel logos are an offline asset: parse it off the main
        // thread so the first screen is not delayed by it. A killed process can
        // leave timeshift session directories behind; reap those here too.
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            bestEffort {
                com.iptvplayer.core.player.timeshift.TimeshiftSession.reapOrphans(cacheDir)
            }
            com.iptvplayer.core.data.logo.PublicLogoIndex.ensureLoaded(this@IptvApplication)
        }
    }

    private fun isDebuggable(): Boolean =
        applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0

    /**
     * The work that needs WorkManager starts once the app is on screen.
     *
     * Initialising WorkManager walks the job scheduler of the system and
     * reconciles the pending jobs, and on a television that is a second of
     * work the viewer does not need before the first frame. The screen comes
     * first, the background work follows.
     */
    fun startBackgroundWork() {
        if (backgroundWorkStarted) return
        backgroundWorkStarted = true

        // A recording whose window opened while the app was closed still gets
        // one chance to run (or to be marked missed) on the next start.
        appScope.launch { recordingSchedule.reschedulePending() }

        // The TV home row follows the channels the user pinned.
        appScope.launch { bestEffort { tvHomePublisher.publish() } }

        // Background refreshes follow the settings, wherever they are changed.
        appScope.launch {
            settings.settings
                .distinctUntilChanged()
                .collectLatest { snapshot ->
                    syncScheduler.applySchedule(
                        refreshIntervalHours = snapshot.refreshIntervalHours,
                        epgSyncEnabled = snapshot.autoRefreshEnabled && snapshot.epgSyncEnabled,
                        syncOnWifiOnly = snapshot.syncOnWifiOnly,
                    )
                }
        }

        // Opening the app after a long break should not show empty lists while
        // the user waits for the next periodic refresh.
        appScope.launch {
            val snapshot = settings.settings.first()
            syncScheduler.ensureFreshData(snapshot.refreshIntervalHours)
        }

        ReminderWorker.schedule(this)
    }

    /**
     * The images share the client of the app: one connection pool and one
     * handshake with the provider instead of two, which is what the first
     * screen of logos pays for.
     */
    override fun newImageLoader(context: android.content.Context): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { httpClient })) }
            .crossfade(true)
            .apply {
                // Image failures are silent by design; the debug logger is the
                // only way to see the status code behind a missing logo.
                if (isDebuggable()) logger(coil3.util.DebugLogger())
            }
            .build()

    private var backgroundWorkStarted = false
}
