package com.iptvplayer.core.data.remote

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

data class XtreamEndpoint(
    val baseUrl: String,
    val username: String,
    val password: String,
) {
    val isComplete: Boolean get() = username.isNotBlank() && password.isNotBlank()
}

/**
 * URL handling for Xtream Codes panels.
 *
 * Providers hand out very different links for the same account
 * (`player_api.php?...`, `get.php?...&type=m3u_plus`, a bare `host:port`). All of
 * them are normalised into a [XtreamEndpoint] so the rest of the app always talks
 * to the same shape.
 */
object XtreamUrls {

    private const val PLAYER_API = "player_api.php"
    private const val GET_PHP = "get.php"
    private const val XMLTV_API = "xmltv.php"

    fun looksLikeXtream(url: String): Boolean {
        val path = url.lowercase()
        return path.contains(PLAYER_API) || path.contains(GET_PHP) || path.contains(XMLTV_API)
    }

    fun isPlaylistFile(url: String): Boolean {
        val path = url.substringBefore('?').lowercase()
        return path.endsWith(".m3u") || path.endsWith(".m3u8") || path.endsWith(".m3u_plus")
    }

    /**
     * Accepts a bare server URL or any of the API links a provider gives out, and
     * returns the endpoint to talk to. Credentials typed by the user win over the
     * ones embedded in the URL.
     */
    fun normalise(rawUrl: String, username: String?, password: String?): XtreamEndpoint? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        val withScheme = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "http://$trimmed"
        }
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null

        val query = parseQuery(uri.rawQuery)
        val user = username?.trim()?.takeIf { it.isNotEmpty() } ?: query["username"].orEmpty()
        val pass = password?.takeIf { it.isNotEmpty() } ?: query["password"].orEmpty()

        // Drop the API script (and anything after it) to get the server root.
        val rawPath = uri.rawPath.orEmpty()
        val basePath = when {
            rawPath.endsWith(".php", ignoreCase = true) -> rawPath.substringBeforeLast('/')
            else -> rawPath.trimEnd('/')
        }
        val port = if (uri.port > 0) ":${uri.port}" else ""
        val scheme = (uri.scheme ?: "http").lowercase()
        val base = "$scheme://$host$port$basePath".trimEnd('/')
        return XtreamEndpoint(baseUrl = base, username = user, password = pass)
    }

    fun apiUrl(endpoint: XtreamEndpoint, action: String? = null, extra: Map<String, String> = emptyMap()): String {
        val builder = StringBuilder(endpoint.baseUrl)
            .append('/').append(PLAYER_API)
            .append("?username=").append(encode(endpoint.username))
            .append("&password=").append(encode(endpoint.password))
        if (action != null) builder.append("&action=").append(encode(action))
        for ((key, value) in extra) {
            builder.append('&').append(encode(key)).append('=').append(encode(value))
        }
        return builder.toString()
    }

    fun liveStreamUrl(endpoint: XtreamEndpoint, streamId: String, extension: String = "ts"): String =
        "${endpoint.baseUrl}/live/${encode(endpoint.username)}/${encode(endpoint.password)}" +
            "/$streamId.$extension"

    fun movieStreamUrl(endpoint: XtreamEndpoint, streamId: String, extension: String): String =
        "${endpoint.baseUrl}/movie/${encode(endpoint.username)}/${encode(endpoint.password)}" +
            "/$streamId.$extension"

    fun seriesStreamUrl(endpoint: XtreamEndpoint, episodeId: String, extension: String): String =
        "${endpoint.baseUrl}/series/${encode(endpoint.username)}/${encode(endpoint.password)}" +
            "/$episodeId.$extension"

    /**
     * Best-effort Xtream timeshift template for the provider archive.
     *
     * Panels agree on `/timeshift/{user}/{pass}/{duration}/{start}/{id}.{ext}`
     * with the start written as `yyyy-MM-dd:HH-mm`, but not all of them do.
     * When a panel differs the catch-up action fails to play; the live channel
     * is untouched.
     */
    fun catchupTemplate(endpoint: XtreamEndpoint, streamId: String, extension: String = "ts"): String =
        "${endpoint.baseUrl}/timeshift/${encode(endpoint.username)}/${encode(endpoint.password)}" +
            "/{durmin}/{start:yyyy-MM-dd:HH-mm}/$streamId.$extension"

    fun xmltvUrl(endpoint: XtreamEndpoint): String =
        "${endpoint.baseUrl}/$XMLTV_API?username=${encode(endpoint.username)}" +
            "&password=${encode(endpoint.password)}"

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split('&')
            .mapNotNull { part ->
                val key = part.substringBefore('=', "")
                if (key.isEmpty()) return@mapNotNull null
                val value = part.substringAfter('=', "")
                decode(key) to decode(value)
            }
            .toMap()
    }

    private fun encode(value: String): String = runCatching {
        URLEncoder.encode(value, "UTF-8")
    }.getOrDefault(value)

    private fun decode(value: String): String = runCatching {
        URLDecoder.decode(value, "UTF-8")
    }.getOrDefault(value)
}
