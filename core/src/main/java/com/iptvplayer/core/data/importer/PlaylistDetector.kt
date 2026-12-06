package com.iptvplayer.core.data.importer

import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.remote.XtreamUrls

data class DetectedPlaylist(
    val type: PlaylistType,
    val normalisedUrl: String,
    val username: String,
    val password: String,
    val suggestedName: String,
)

/**
 * Works out what the user pasted.
 *
 * Providers hand out links in a dozen shapes, so the app decides instead of
 * asking: an API link or anything paired with credentials is Xtream, a `.m3u`
 * link is a plain playlist, and a bare URL with credentials is Xtream too.
 */
object PlaylistDetector {

    fun detect(rawUrl: String, username: String?, password: String?): DetectedPlaylist? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        val hasCredentials = !username.isNullOrBlank() && !password.isNullOrBlank()

        // Stalker / MAG portals: a portal URL paired with a MAC address. The MAC
        // is carried in the username field so the rest of the pipeline (which
        // keys credentials off username/password) does not need a new shape.
        if (looksLikeStalker(trimmed)) {
            val mac = username?.trim().orEmpty()
            if (mac.isNotBlank()) {
                return DetectedPlaylist(
                    type = PlaylistType.STALKER,
                    normalisedUrl = trimmed.trimEnd('/'),
                    username = mac,
                    password = password.orEmpty(),
                    suggestedName = nameFromHost(trimmed),
                )
            }
        }

        if (XtreamUrls.looksLikeXtream(trimmed) || (hasCredentials && !XtreamUrls.isPlaylistFile(trimmed))) {
            val endpoint = XtreamUrls.normalise(trimmed, username, password) ?: return null
            if (endpoint.isComplete || XtreamUrls.looksLikeXtream(trimmed)) {
                return DetectedPlaylist(
                    type = PlaylistType.XTREAM,
                    normalisedUrl = endpoint.baseUrl,
                    username = endpoint.username,
                    password = endpoint.password,
                    suggestedName = nameFromHost(endpoint.baseUrl),
                )
            }
        }

        return DetectedPlaylist(
            type = PlaylistType.M3U,
            normalisedUrl = trimmed,
            username = username.orEmpty(),
            password = password.orEmpty(),
            suggestedName = nameFromUrl(trimmed),
        )
    }

    private fun looksLikeStalker(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("portal.php") || lower.contains("/stalker") ||
            lower.contains("/c/") || lower.endsWith("/c")
    }

    private fun nameFromHost(url: String): String {
        // Drop the scheme, the path and any userinfo (user:pass@) before the
        // host, and keep IPv6 literals (which are full of colons) in brackets.
        val authority = url.substringAfter("://").substringBefore('/').substringAfterLast('@')
        val host = if (authority.startsWith("[")) {
            authority.substringBefore(']') + "]"
        } else {
            authority.substringBefore(':')
        }
        return host.ifBlank { "Xtream playlist" }
    }

    private fun nameFromUrl(url: String): String {
        val file = url.substringBefore('?').trimEnd('/').substringAfterLast('/')
        val name = file.substringBeforeLast('.').replace('-', ' ').replace('_', ' ').trim()
        return name.ifBlank { "Playlist" }.take(40)
    }
}
