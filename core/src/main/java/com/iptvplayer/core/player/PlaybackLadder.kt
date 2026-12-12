package com.iptvplayer.core.player

import androidx.media3.common.MimeTypes

/** One thing to try: a URL plus the container hint, when there is one. */
data class PlaybackAttempt(val url: String, val mimeHint: String?)

/**
 * The order in which a channel is tried.
 *
 * The primary URL is tried with every container hint the extension suggests
 * (a `.m3u8` served as MPEG-TS is common). Only when those are exhausted do the
 * user's alternative sources come in, in the order they were added, each
 * sniffed by the player. A duplicate or blank alternative never enters the
 * ladder, so a failover cannot loop on the URL that just failed.
 */
object PlaybackLadder {

    fun build(
        primaryUrl: String,
        primaryHints: List<String?>,
        alternatives: List<String>,
    ): List<PlaybackAttempt> {
        val hints = primaryHints.ifEmpty { listOf(null) }
        val primary = hints.map { PlaybackAttempt(primaryUrl, it) }
        val extra = alternatives.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != primaryUrl }
            .distinct()
            .map { PlaybackAttempt(it, null) }
        return primary + extra
    }
}

/**
 * What the player should open for one ladder attempt.
 *
 * When the loopback proxy serves the channel, the URL is its HLS playlist and
 * the MIME type has to say so. The ladder's hint describes the upstream URL;
 * handing it over makes Media3 parse the playlist as MPEG-TS, which fails the
 * first attempt of every channel and leaves the reconnect policy to clean up.
 */
fun playbackSource(
    proxyUri: String?,
    attempt: PlaybackAttempt?,
    fallbackUrl: String,
): PlaybackAttempt = if (proxyUri != null) {
    PlaybackAttempt(proxyUri, MimeTypes.APPLICATION_M3U8)
} else {
    attempt ?: PlaybackAttempt(fallbackUrl, null)
}
