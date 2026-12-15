package com.iptvplayer.core.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.repo.EpgRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
import com.iptvplayer.core.data.repo.rethrowIfCancelled
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first

/**
 * Refreshes playlists (and, when enabled, their guides) in the background.
 *
 * Accepts an optional playlist id so the same worker serves both the periodic
 * refresh and a single "refresh now" action from the UI.
 */
@HiltWorker
class RefreshPlaylistsWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val playlists: PlaylistRepository,
    private val epg: EpgRepository,
    private val settings: SettingsRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val snapshot = settings.settings.first()
        val targetId = inputData.getLong(KEY_PLAYLIST_ID, NO_PLAYLIST)
        // "Refresh now" is an explicit user request: it overrides the schedule,
        // which the periodic work (no flag set) still honours.
        val onDemand = inputData.getBoolean(KEY_ON_DEMAND, false)

        val enabledPlaylists = if (targetId > 0L) emptyList() else playlists.playlists()
        val attemptedIds = if (targetId > 0L) {
            setOf(targetId)
        } else {
            enabledPlaylists.mapTo(HashSet()) { it.id }
        }
        // Retry only needs to know which attempted playlists failed; the
        // provider's message has no reader here, so it is not kept.
        val failed = HashSet<Long>()

        if (targetId > 0L) {
            runCatching { playlists.refresh(targetId) }
                .onFailure {
                    rethrowIfCancelled(it)
                    failed += targetId
                }
        } else {
            if (!snapshot.autoRefreshEnabled && !onDemand) return Result.success()
            playlists.refreshAll().forEach { (playlist, _) ->
                failed += playlist.id
            }
        }

        if (snapshot.epgSyncEnabled || onDemand) {
            val targets = if (targetId > 0L) {
                // An explicit refresh of a playlist must reach its guide even
                // when the playlist is currently disabled in the library.
                listOfNotNull(playlists.playlist(targetId))
                    .filter { it.epgSources().isNotEmpty() }
            } else {
                enabledPlaylists.filter { it.epgSources().isNotEmpty() }
            }
            for (playlist in targets) {
                // Cancelling this worker (or replacing the one-shot refresh)
                // must stop the loop instead of being counted as a failure.
                runCatching { epg.sync(playlist.id) }.onFailure {
                    rethrowIfCancelled(it)
                    failed += playlist.id
                }
            }
        }

        val everythingFailed = attemptedIds.isNotEmpty() && attemptedIds.all { it in failed }
        return when {
            !everythingFailed -> Result.success()
            // Back off instead of hammering an unreachable provider.
            runAttemptCount < MAX_RETRIES -> Result.retry()
            else -> Result.success()
        }
    }

    companion object {
        const val KEY_PLAYLIST_ID = "playlist_id"
        const val NO_PLAYLIST = -1L
        /** Set by SyncScheduler for a sync the user explicitly asked for. */
        const val KEY_ON_DEMAND = "on_demand"
        /** Shared with EpgSyncWorker: one retry policy for background syncs. */
        const val MAX_RETRIES = 3
    }
}
