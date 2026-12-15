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
 * Downloads the XMLTV guide of every enabled playlist that has one, or of the
 * single playlist named in its input data for an on-demand sync.
 */
@HiltWorker
class EpgSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val playlists: PlaylistRepository,
    private val epg: EpgRepository,
    private val settings: SettingsRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val snapshot = settings.settings.first()
        // "Sync the guide now" is an explicit user request: it overrides the
        // setting, which the periodic work (no flag set) still honours.
        val onDemand = inputData.getBoolean(KEY_ON_DEMAND, false)
        if (!snapshot.epgSyncEnabled && !onDemand) return Result.success()

        val targetId = inputData.getLong(KEY_PLAYLIST_ID, NO_PLAYLIST)
        val targets = if (targetId > 0L) {
            // Explicit guide sync for one playlist: disabled rows are part of
            // the library and must still be syncable on demand.
            listOfNotNull(playlists.playlist(targetId))
                .filter { it.epgSources().isNotEmpty() }
        } else {
            playlists.playlists().filter { it.epgSources().isNotEmpty() }
        }
        if (targets.isEmpty()) return Result.success()

        var failures = 0
        for (playlist in targets) {
            runCatching { epg.sync(playlist.id) }.onFailure {
                // A cancelled worker must stop, not count towards retrying.
                rethrowIfCancelled(it)
                failures++
            }
        }
        // Retry only when the whole attempt failed, matching RefreshPlaylistsWorker.
        val everythingFailed = failures == targets.size
        return if (everythingFailed && runAttemptCount < RefreshPlaylistsWorker.MAX_RETRIES) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        const val KEY_PLAYLIST_ID = RefreshPlaylistsWorker.KEY_PLAYLIST_ID
        const val NO_PLAYLIST = RefreshPlaylistsWorker.NO_PLAYLIST
        const val KEY_ON_DEMAND = RefreshPlaylistsWorker.KEY_ON_DEMAND
    }
}
