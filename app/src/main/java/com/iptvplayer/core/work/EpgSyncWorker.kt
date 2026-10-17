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

/** Downloads the XMLTV guide of every playlist that has one. */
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
        if (!snapshot.epgSyncEnabled) return Result.success()

        val targetId = inputData.getLong(KEY_PLAYLIST_ID, NO_PLAYLIST)
        val targets = playlists.playlists()
            .filter { !it.epgUrl.isNullOrBlank() }
            .filter { targetId <= 0L || it.id == targetId }
        if (targets.isEmpty()) return Result.success()

        var failures = 0
        for (playlist in targets) {
            runCatching { epg.sync(playlist.id) }.onFailure { failures++ }
        }
        val allFailed = failures == targets.size
        return if (allFailed && runAttemptCount < 3) Result.retry() else Result.success()
    }

    companion object {
        const val KEY_PLAYLIST_ID = RefreshPlaylistsWorker.KEY_PLAYLIST_ID
        const val NO_PLAYLIST = RefreshPlaylistsWorker.NO_PLAYLIST
    }
}
