package com.iptvplayer.core.common

import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Builds the archive URL of a programme from the provider's archive type,
 * following the `catchup-type` rules providers use in their M3U files.
 *
 * Known types: `default`, `append`, `shift` (also the fallback), `archive`,
 * `timeshift`, `flussonic` and its `-hls`/`-dash`/`-ts` variants, and `xc`
 * (Xtream Codes). An unknown type returns null: nothing is guessed.
 */
object CatchupResolver {

    private val XC_START = DateTimeFormatter.ofPattern("yyyy-MM-dd:HH-mm")
        .withZone(ZoneId.systemDefault())

    fun resolve(
        type: String?,
        liveUrl: String,
        source: String?,
        startUtcMs: Long,
        endUtcMs: Long,
        nowUtcMs: Long,
        channel: String = "",
        id: String = "",
        login: String = "",
        password: String = "",
        token: String = "",
    ): String? {
        val start = startUtcMs / 1000
        val end = endUtcMs / 1000
        val now = nowUtcMs / 1000
        val duration = (end - start).coerceAtLeast(0)
        val template = source?.trim()?.takeIf { it.isNotEmpty() }
        val kind = type?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            ?: if (template == null) "shift" else "default"

        // A non-default/append type with a source applies its rule to the source.
        val base = when {
            template == null -> liveUrl
            kind == "append" -> appendQuery(liveUrl, template)
            else -> template
        }
        fun fill(url: String) = CatchupTemplate.expand(
            template = url,
            startUtcMs = startUtcMs,
            endUtcMs = endUtcMs,
            nowUtcMs = nowUtcMs,
            channel = channel,
            id = id,
            login = login,
            password = password,
            token = token,
        )

        return when (kind) {
            "default", "append" -> fill(base)
            "shift" -> addQuery(fill(base), "utc=$start&lutc=$now")
            "archive" -> addQuery(fill(base), "archive=$start&archive_end=$end")
            "timeshift" -> addQuery(fill(base), "timeshift=$start&timenow=$now")
            "flussonic" -> flussonic(fill(base), start, duration, mode = null)
            "flussonic-hls" -> flussonic(fill(base), start, duration, mode = "hls")
            "flussonic-dash" -> flussonic(fill(base), start, duration, mode = "dash")
            "flussonic-ts", "fs" -> flussonic(fill(base), start, duration, mode = "ts")
            "xc" -> xtreamCodes(fill(base), login, password, start, duration)
            else -> null
        }
    }

    private fun appendQuery(url: String, query: String): String {
        val clean = query.removePrefix("?").removePrefix("&")
        return addQuery(url, clean)
    }

    private fun addQuery(url: String, query: String): String =
        url + (if (url.contains('?')) "&" else "?") + query

    /** `/index.m3u8` becomes `archive-{start}-{duration}.m3u8`, etc. */
    private fun flussonic(url: String, start: Long, duration: Long, mode: String?): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val path = uri.path ?: return null
        val last = path.substringAfterLast('/')
        val resolved = mode ?: when {
            last.endsWith(".mpd") -> "dash"
            last.endsWith(".ts") -> "ts"
            else -> "hls"
        }
        val newLast = when (resolved) {
            "dash" -> "archive-$start-$duration.mpd"
            "ts" -> "timeshift_abs-$start.ts"
            else -> when (last) {
                "index.m3u8" -> "archive-$start-$duration.m3u8"
                "video.m3u8" -> "video-$start-$duration.m3u8"
                else -> "timeshift_abs-$start.m3u8"
            }
        }
        val newPath = path.substringBeforeLast('/', "") + "/" + newLast
        return URI(uri.scheme, uri.authority, newPath, uri.query, uri.fragment).toString()
    }

    /**
     * `http://host/live/user/pass/123.ts` becomes the panel's timeshift.php
     * endpoint with the programme window.
     */
    private fun xtreamCodes(
        url: String,
        login: String,
        password: String,
        start: Long,
        duration: Long,
    ): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val authority = uri.authority ?: return null
        val streamId = (uri.path ?: return null).substringAfterLast('/').substringBeforeLast('.')
        if (streamId.isEmpty()) return null
        val scheme = uri.scheme ?: "http"
        val startText = XC_START.format(Instant.ofEpochSecond(start))
        return "$scheme://$authority/streaming/timeshift.php" +
            "?username=$login&password=$password&stream=$streamId" +
            "&start=$startText&duration=${duration / 60}"
    }
}
