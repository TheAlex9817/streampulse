package com.iptvplayer.core.player

import androidx.media3.common.MimeTypes
import com.iptvplayer.core.player.timeshift.TimeshiftSource

/** One thing to try: a URL plus the container hint, when there is one. */
data class PlaybackAttempt(val url: String, val mimeHint: String?)

/**
 * The order in which a channel is tried.
 *
 * The primary URL is tried with every container hint the extension suggests
 * (a `.m3u8` served as MPEG-TS is common). Only when those are exhausted do the
 * user's alternative sources come in, in their configured order, each sniffed
 * by the player. A duplicate or blank alternative never enters the ladder, so
 * a failover cannot loop on the URL that just failed.
 *
 * For live channels the explicit source order is refined by [SourceStability]:
 * a source with real playback history can be promoted or demoted, while
 * unknown sources and ties keep the order the user configured. Every hint of
 * a source stays grouped with its URL.
 */
object PlaybackLadder {

    /** Unique equivalent source URLs in explicit order: primary first. */
    fun sources(primaryUrl: String, alternatives: List<String>): List<String> {
        val extra = alternatives.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != primaryUrl }
            .distinct()
        return listOf(primaryUrl) + extra
    }

    fun build(
        primaryUrl: String,
        primaryHints: List<String?>,
        alternatives: List<String>,
        stability: (String) -> SourceStats? = { null },
    ): List<PlaybackAttempt> {
        val hints = primaryHints.ifEmpty { listOf(null) }
        val ordered = SourceStability.rank(sources(primaryUrl, alternatives), stability)
        return ordered.flatMap { url ->
            if (url == primaryUrl) {
                hints.map { PlaybackAttempt(url, it) }
            } else {
                listOf(PlaybackAttempt(url, null))
            }
        }
    }
}

/**
 * What the player should open for one ladder attempt.
 *
 * A timeshift session is a source factory: while it can serve its window the
 * player opens its loopback HLS playlist; if the proxy failed before its first
 * segment (or was bypassed after such a failure), the player opens the real
 * upstream attempt with its own hint so the ladder can then try the real
 * alternative URLs. When no proxy is involved the attempt keeps its own hint.
 */
fun playbackSource(
    source: TimeshiftSource?,
    attempt: PlaybackAttempt?,
    fallbackUrl: String,
    bypassProxy: Boolean = false,
): PlaybackAttempt {
    val upstream = attempt ?: PlaybackAttempt(fallbackUrl, null)
    if (source == null || bypassProxy || !source.servesProxy) return upstream
    return PlaybackAttempt(source.playlistUrl, MimeTypes.APPLICATION_M3U8)
}

/**
 * The media item Cast receives. Cast always gets the original upstream
 * attempt, never `127.0.0.1`: the television cannot reach this device's
 * loopback server.
 */
fun castSource(attempt: PlaybackAttempt?, fallbackUrl: String): PlaybackAttempt =
    attempt ?: PlaybackAttempt(fallbackUrl, null)
