package com.iptvplayer.core.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.repo.EpgRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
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

        val failures: List<Pair<Long, String>> = if (targetId > 0L) {
            listOfNotNull(
                runCatching { playlists.refresh(targetId) }
                    .exceptionOrNull()
                    ?.let { targetId to (it.message ?: "Import failed") },
            )
        } else {
            if (!snapshot.autoRefreshEnabled) return Result.success()
            playlists.refreshAll().map { (playlist, message) -> playlist.id to message }
        }

        if (snapshot.epgSyncEnabled) {
            val withGuide = playlists.playlists().filter { !it.epgUrl.isNullOrBlank() }
            val targets = if (targetId > 0L) withGuide.filter { it.id == targetId } else withGuide
            for (playlist in targets) {
                runCatching { epg.sync(playlist.id) }
            }
        }

        val everythingFailed = failures.isNotEmpty() &&
            (targetId > 0L || failures.size == playlists.count())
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
        private const val MAX_RETRIES = 3
    }
}
