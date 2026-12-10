package com.iptvplayer.core.account

import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.remote.XtreamClient
import com.iptvplayer.core.data.remote.XtreamUrls
import com.iptvplayer.core.data.repo.PlaylistRepository
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Refreshes the provider's account snapshot when playback fails.
 *
 * The panel knows why it refused (expired, connection limit, ban) but the
 * failure itself only says "403". Asking the provider again right after a
 * failure turns that into a sentence the viewer can act on. Throttled so a
 * failing channel cannot hammer the panel.
 */
@Singleton
class AccountRefresher @Inject constructor(
    private val playlists: PlaylistRepository,
    private val xtream: XtreamClient,
) {

    private val lastAttempt = ConcurrentHashMap<Long, Long>()

    /** Returns the fresh snapshot, or null for M3U/Stalker or when throttled. */
    suspend fun refresh(playlistId: Long): AccountSnapshot? {
        val now = System.currentTimeMillis()
        val previous = lastAttempt[playlistId]
        if (previous != null && now - previous < THROTTLE_MS) return null
        val playlist = playlists.playlist(playlistId) ?: return null
        if (playlist.type != PlaylistType.XTREAM) return null
        val endpoint = XtreamUrls.normalise(playlist.url, playlist.username, playlist.password)
            ?: return null
        lastAttempt[playlistId] = now
        return runCatching {
            val account = xtream.authenticate(endpoint)
            playlists.setAccountSnapshot(playlistId, account)
            AccountSnapshot(
                status = account.status,
                expiresAtEpochSeconds = account.expiresAtEpochSeconds,
                maxConnections = account.maxConnections,
                activeConnections = account.activeConnections,
                trial = account.isTrialAccount,
            )
        }.getOrNull()
    }

    private companion object {
        const val THROTTLE_MS = 15_000L
    }
}
