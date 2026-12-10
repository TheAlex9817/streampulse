package com.iptvplayer.core.data.repo

import com.iptvplayer.core.data.importer.DetectedPlaylist
import com.iptvplayer.core.data.importer.ImportResult
import com.iptvplayer.core.data.importer.PlaylistDetector
import com.iptvplayer.core.data.importer.PlaylistImporter
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * `runCatching` and `catch (e: Exception)` swallow CancellationException; left
 * alone, a cancelled worker keeps hitting the network and the database. Call
 * this first in every broad failure handler.
 */
internal fun rethrowIfCancelled(e: Throwable) {
    if (e is CancellationException) throw e
}

data class PlaylistDraft(
    val name: String,
    val type: PlaylistType,
    val url: String,
    val username: String? = null,
    val password: String? = null,
    val epgUrl: String? = null,
    /** Extra guide sources, newline separated. */
    val epgUrls: String? = null,
    val userAgent: String? = null,
    val autoRefresh: Boolean = true,
)

@Singleton
class PlaylistRepository @Inject constructor(
    private val db: AppDatabase,
    private val importer: PlaylistImporter,
) {

    fun observePlaylists(): Flow<List<Playlist>> = db.playlistDao().observeAll()

    fun observePlaylist(id: Long): Flow<Playlist?> = db.playlistDao().observeById(id)

    suspend fun playlists(): List<Playlist> = db.playlistDao().enabled()

    /** Every playlist, disabled ones included, for backup and restore. */
    suspend fun allPlaylists(): List<Playlist> = db.playlistDao().all()

    suspend fun playlist(id: Long): Playlist? = db.playlistDao().byId(id)

    suspend fun count(): Int = db.playlistDao().count()

    /** Stores a new playlist and immediately imports its channels. */
    suspend fun addAndImport(draft: PlaylistDraft): Long {
        val playlist = buildPlaylist(draft)
        if (playlist.url.isBlank()) throw IOException("The server address is required")
        if (playlist.type == PlaylistType.XTREAM && !playlist.hasCredentials) {
            throw IOException("Username and password are required for Xtream playlists")
        }
        val id = db.playlistDao().insert(playlist)
        try {
            importer.refresh(playlist.copy(id = id))
        } catch (e: Exception) {
            // A cancelled coroutine must propagate, not delete the fresh row.
            rethrowIfCancelled(e)
            // A failed import must not leave an empty playlist behind: the user
            // would see a dead entry and could not tell it apart from a source
            // that simply has no channels.
            db.playlistDao().deleteById(id)
            throw e
        }
        return id
    }

    /** Re-imports a playlist. Throws with a readable message when it fails. */
    suspend fun refresh(id: Long): ImportResult {
        val playlist = db.playlistDao().byId(id) ?: throw IOException("Playlist not found")
        return importer.refresh(playlist)
    }

    /** Re-imports every enabled playlist. Returns the playlists that failed. */
    suspend fun refreshAll(): List<Pair<Playlist, String>> {
        val failures = ArrayList<Pair<Playlist, String>>()
        for (playlist in db.playlistDao().enabled()) {
            runCatching { importer.refresh(playlist) }
                .onFailure {
                    rethrowIfCancelled(it)
                    failures += playlist to (it.message ?: "Import failed")
                }
        }
        return failures
    }

    suspend fun update(playlist: Playlist) = db.playlistDao().update(playlist)

    /** Persists the provider's answer about the account (Xtream only). */
    suspend fun setAccountSnapshot(playlistId: Long, account: com.iptvplayer.core.data.remote.XtreamAccount) {
        db.playlistDao().setAccountSnapshot(
            id = playlistId,
            status = account.status,
            expiresAt = account.expiresAtEpochSeconds,
            maxConnections = account.maxConnections,
            activeConnections = account.activeConnections,
            trial = account.isTrialAccount,
            checkedAt = System.currentTimeMillis(),
        )
    }

    suspend fun setEnabled(id: Long, enabled: Boolean) = db.playlistDao().setEnabled(id, enabled)

    suspend fun setEpgUrls(id: Long, epgUrl: String?, epgUrls: String?) =
        db.playlistDao().setEpgUrls(id, epgUrl, epgUrls)

    suspend fun delete(id: Long) = db.playlistDao().deleteById(id)

    fun detect(url: String, username: String?, password: String?): DetectedPlaylist? =
        PlaylistDetector.detect(url, username, password)

    private fun buildPlaylist(draft: PlaylistDraft): Playlist {
        val detected = PlaylistDetector.detect(draft.url, draft.username, draft.password)
        val type = detected?.type ?: draft.type
        val url = detected?.normalisedUrl ?: draft.url.trim()
        val name = draft.name.trim().takeIf { it.isNotEmpty() }
            ?: detected?.suggestedName
            ?: "Playlist"
        return Playlist(
            name = name,
            type = type,
            url = url,
            username = draft.username?.trim()?.takeIf { it.isNotEmpty() } ?: detected?.username,
            password = draft.password?.takeIf { it.isNotEmpty() } ?: detected?.password,
            epgUrl = draft.epgUrl?.trim()?.takeIf { it.isNotEmpty() },
            epgUrls = draft.epgUrls?.trim()?.takeIf { it.isNotEmpty() },
            userAgent = draft.userAgent?.trim()?.takeIf { it.isNotEmpty() },
            autoRefresh = draft.autoRefresh,
        )
    }
}
