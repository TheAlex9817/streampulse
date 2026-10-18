package com.iptvplayer

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.remote.UserAgentHolder
import com.iptvplayer.core.di.ApplicationScope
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
class IptvApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var settings: SettingsRepository

    @Inject
    lateinit var userAgentHolder: UserAgentHolder

    @Inject
    lateinit var syncScheduler: SyncScheduler

    @Inject
    @ApplicationScope
    lateinit var appScope: CoroutineScope

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()

        // The User-Agent has to be readable without suspending: the network
        // interceptors and the player data source ask for it on every request.
        appScope.launch {
            settings.settings
                .map { it.userAgent }
                .distinctUntilChanged()
                .collectLatest { userAgentHolder.set(it) }
        }

        // Background refreshes follow the settings, wherever they are changed.
        appScope.launch {
            settings.settings
                .map { Triple(it.autoRefreshEnabled, it.refreshIntervalHours, it.epgSyncEnabled) }
                .distinctUntilChanged()
                .collectLatest { (autoRefresh, hours, epgSync) ->
                    syncScheduler.applySchedule(
                        refreshIntervalHours = hours,
                        epgSyncEnabled = autoRefresh && epgSync,
                    )
                }
        }

        // Opening the app after a long break should not show empty lists while
        // the user waits for the next periodic refresh.
        appScope.launch {
            val snapshot = settings.settings.first()
            syncScheduler.ensureFreshData(snapshot.refreshIntervalHours)
        }

        // Reminders: notification channel + periodic worker.
        ReminderWorker.createChannel(this)
        ReminderWorker.schedule(this)
    }
}
