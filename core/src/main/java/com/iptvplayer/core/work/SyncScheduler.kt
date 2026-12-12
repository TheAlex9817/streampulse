package com.iptvplayer.core.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.iptvplayer.core.data.repo.PlaylistRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single place that decides when background refreshes happen.
 *
 * Periodic work is rescheduled rather than duplicated (`UPDATE` policy), so
 * changing the interval in Settings takes effect immediately.
 */
@Singleton
class SyncScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val playlists: PlaylistRepository,
) {

    private val workManager: WorkManager get() = WorkManager.getInstance(context)

    fun applySchedule(
        refreshIntervalHours: Int,
        epgSyncEnabled: Boolean,
        syncOnWifiOnly: Boolean,
    ) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (syncOnWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED,
            )
            .setRequiresBatteryNotLow(true)
            .build()

        workManager.enqueueUniquePeriodicWork(
            REFRESH_PERIODIC,
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<RefreshPlaylistsWorker>(
                refreshPeriodHours(refreshIntervalHours),
                TimeUnit.HOURS,
            )
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build(),
        )

        if (epgSyncEnabled) {
            workManager.enqueueUniquePeriodicWork(
                EPG_PERIODIC,
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<EpgSyncWorker>(EPG_INTERVAL_HOURS, TimeUnit.HOURS)
                    .setConstraints(constraints)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                    .build(),
            )
        } else {
            workManager.cancelUniqueWork(EPG_PERIODIC)
        }
    }

    /** One-off refresh, triggered from the UI (pull to refresh, add playlist...). */
    fun refreshNow(playlistId: Long? = null) {
        enqueueRefresh(playlistId, onDemand = true)
    }

    private fun enqueueRefresh(playlistId: Long?, onDemand: Boolean) {
        val data = Data.Builder()
            .putLong(RefreshPlaylistsWorker.KEY_PLAYLIST_ID, playlistId ?: RefreshPlaylistsWorker.NO_PLAYLIST)
            // An explicit one-off sync overrides the auto-refresh setting;
            // the stale-data top-up below still honours it.
            .putBoolean(RefreshPlaylistsWorker.KEY_ON_DEMAND, onDemand)
            .build()
        workManager.enqueueUniqueWork(
            REFRESH_ONE_SHOT,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<RefreshPlaylistsWorker>()
                .setInputData(data)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build(),
        )
    }

    fun syncGuideNow(playlistId: Long? = null) {
        val data = Data.Builder()
            .putLong(EpgSyncWorker.KEY_PLAYLIST_ID, playlistId ?: EpgSyncWorker.NO_PLAYLIST)
            // "Sync the guide now" is an explicit request: it runs even when
            // the automatic guide sync is disabled.
            .putBoolean(EpgSyncWorker.KEY_ON_DEMAND, true)
            .build()
        workManager.enqueueUniqueWork(
            EPG_ONE_SHOT,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<EpgSyncWorker>()
                .setInputData(data)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
    }

    /**
     * Called at startup: only kicks off a refresh when the data has gone stale,
     * so opening the app is instant on a fresh install or a fast return.
     */
    suspend fun ensureFreshData(refreshIntervalHours: Int) {
        val lastRefresh = playlists.observePlaylists().first()
            .filter { it.enabled }
            .mapNotNull { it.lastRefreshedAt }
            .maxOrNull() ?: 0L
        val stale = lastRefresh == 0L ||
            System.currentTimeMillis() - lastRefresh > refreshIntervalHours * HOUR_MS
        if (stale && playlists.count() > 0) enqueueRefresh(null, onDemand = false)
    }

    private companion object {
        const val REFRESH_PERIODIC = "periodic_playlist_refresh"
        const val EPG_PERIODIC = "periodic_epg_sync"
        const val REFRESH_ONE_SHOT = "manual_playlist_refresh"
        const val EPG_ONE_SHOT = "manual_epg_sync"
        const val EPG_INTERVAL_HOURS = 12L
        const val HOUR_MS = 3_600_000L
    }
}

/**
 * The periodic refresh period, clamped to what WorkManager accepts.
 *
 * The settings and a restored backup are both clamped on read, but this is the
 * last place before the builder: a zero or negative period throws at enqueue
 * time and takes the whole scheduling call with it.
 */
internal fun refreshPeriodHours(raw: Int): Long = raw.coerceIn(1, 168).toLong()
