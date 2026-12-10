package com.iptvplayer.core.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class PlaylistType {
    /** Plain M3U / M3U8 file served over HTTP, or a local file. */
    M3U,

    /** Xtream Codes API (player_api.php). */
    XTREAM,

    /** Stalker / Ministra / MAG portal. */
    STALKER,
}

/**
 * A configured source of channels. One row per playlist the user added.
 *
 * Credentials are stored as-is for now; encrypting them (or moving them to the
 * keystore-backed storage) is planned with the profiles work.
 */
@Entity(tableName = "playlists")
data class Playlist(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: PlaylistType,
    /** Base URL: the M3U file URL, or the Xtream server root. */
    val url: String,
    val username: String? = null,
    val password: String? = null,
    /** MAC address for Stalker portals (e.g. 00:1A:79:xx:xx:xx). */
    val mac: String? = null,
    /** XMLTV source. Taken from the M3U header or built from the Xtream API. */
    val epgUrl: String? = null,
    /** Extra XMLTV sources, newline-separated (an M3U header can declare several). */
    val epgUrls: String? = null,
    val userAgent: String? = null,
    val enabled: Boolean = true,
    val autoRefresh: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val lastRefreshedAt: Long? = null,
    val lastError: String? = null,
    /** HTTP validators for the playlist file (M3U), used for conditional GET. */
    val etag: String? = null,
    val lastModified: String? = null,
    /** HTTP validators for the XMLTV guide, used for conditional GET. */
    val epgEtag: String? = null,
    val epgLastModified: String? = null,
    /** Last account snapshot the provider returned (Xtream only). */
    val accountStatus: String? = null,
    val accountExpiresAt: Long? = null,
    val accountMaxConnections: Int? = null,
    val accountActiveConnections: Int? = null,
    @androidx.room.ColumnInfo(defaultValue = "0") val accountTrial: Boolean = false,
    val accountCheckedAt: Long? = null,
    /** Cached row counts, refreshed after every import. */
    val liveCount: Int = 0,
    val movieCount: Int = 0,
    val seriesCount: Int = 0,
    val epgProgramCount: Int = 0,
) {
    val hasCredentials: Boolean get() = !username.isNullOrBlank() && !password.isNullOrBlank()

    /** Every guide source of this playlist, primary first, without duplicates. */
    fun epgSources(): List<String> =
        (listOfNotNull(epgUrl) + epgUrls.orEmpty().split('\n', '\r', ','))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
}
