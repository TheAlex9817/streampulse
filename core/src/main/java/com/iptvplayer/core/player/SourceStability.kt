package com.iptvplayer.core.player

import java.security.MessageDigest
import kotlinx.serialization.Serializable

/** What the player observed while actually trying a live source. */
enum class SourceEvent {
    PLAYED,
    INTERRUPTED,
    FAILED,
    QUALITY,
}

/**
 * One real playback observation for one source URL.
 *
 * The URL only travels in memory between the player and the session, which
 * turns it into an opaque key before anything is stored or shown.
 */
data class SourceObservation(
    val url: String,
    val event: SourceEvent,
    val width: Int = 0,
    val height: Int = 0,
    val bitrateBps: Long = 0,
    /** The channel the observation belongs to, when the player knows it. */
    val streamId: Long? = null,
)

/** Playback history of one equivalent source, keyed by an opaque URL digest. */
@Serializable
data class SourceStats(
    val plays: Int = 0,
    val interruptions: Int = 0,
    val failures: Int = 0,
    /** Best picture measured while this source was really playing. */
    val width: Int = 0,
    val height: Int = 0,
    val bitrateBps: Long = 0,
    val updatedAt: Long = 0,
) {
    val observations: Int get() = plays + interruptions + failures
    val known: Boolean get() = observations > 0
}

/**
 * Turns playback observations into a stable source order.
 *
 * Unknown sources are neutral: a source with positive history can move ahead
 * of them, a failing one can move behind them, and every unknown source or
 * equal pair keeps the explicit order the user configured. Measured picture
 * quality only breaks a stability tie.
 */
object SourceStability {

    /** Opaque, stable identity of a source URL. Never exposes URL or credentials. */
    fun key(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        val hex = "0123456789abcdef"
        return buildString(digest.size * 2) {
            for (byte in digest) {
                val value = byte.toInt() and 0xFF
                append(hex[value ushr 4])
                append(hex[value and 0x0F])
            }
        }
    }

    /** Applies one actual playback observation, keeping the best measured quality. */
    fun apply(stats: SourceStats, observation: SourceObservation): SourceStats {
        val counted = when (observation.event) {
            SourceEvent.PLAYED -> stats.copy(plays = next(stats.plays))
            SourceEvent.INTERRUPTED -> stats.copy(interruptions = next(stats.interruptions))
            SourceEvent.FAILED -> stats.copy(failures = next(stats.failures))
            SourceEvent.QUALITY -> stats
        }
        if (observation.width <= 0 || observation.height <= 0) return counted
        val hasQuality = stats.width > 0 && stats.height > 0
        val better = !hasQuality || ChannelQuality.better(
            newWidth = observation.width,
            newHeight = observation.height,
            newBitrate = observation.bitrateBps,
            oldWidth = stats.width,
            oldHeight = stats.height,
            oldBitrate = stats.bitrateBps,
        )
        return if (better) {
            counted.copy(
                width = observation.width,
                height = observation.height,
                bitrateBps = observation.bitrateBps,
            )
        } else {
            counted
        }
    }

    private fun next(count: Int): Int = if (count == Int.MAX_VALUE) count else count + 1

    /** Orders equivalent sources, preserving the caller's order for ties/unknowns. */
    fun rank(urls: List<String>, statsFor: (String) -> SourceStats?): List<String> {
        if (urls.size < 2) return urls
        val indexed = urls.mapIndexed { index, url -> RankedSource(index, url, statsFor(url)) }
        return indexed.sortedWith { left, right ->
            val comparison = compare(left.stats, right.stats)
            if (comparison != 0) comparison else left.index.compareTo(right.index)
        }.map { it.url }
    }

    private data class RankedSource(val index: Int, val url: String, val stats: SourceStats?)

    private fun compare(left: SourceStats?, right: SourceStats?): Int {
        if (left == null && right == null) return 0
        val leftScore = scoreFraction(left)
        val rightScore = scoreFraction(right)
        val leftProduct = leftScore.first * rightScore.second
        val rightProduct = rightScore.first * leftScore.second
        if (leftProduct != rightProduct) return if (leftProduct > rightProduct) -1 else 1
        if (left != null && right != null) {
            val leftQuality = left.width > 0 && left.height > 0
            val rightQuality = right.width > 0 && right.height > 0
            if (leftQuality && rightQuality) {
                if (ChannelQuality.better(left.width, left.height, left.bitrateBps, right.width, right.height, right.bitrateBps)) {
                    return -1
                }
                if (ChannelQuality.better(right.width, right.height, right.bitrateBps, left.width, left.height, left.bitrateBps)) {
                    return 1
                }
            }
        }
        return 0
    }

    /**
     * Reliability as an exact fraction: successes are positive, a recoverable
     * interruption costs one and a written-off source costs two. An unknown
     * source is zero, so it sits between a healthy and a failing one.
     */
    private fun scoreFraction(stats: SourceStats?): Pair<Long, Long> {
        if (stats == null || !stats.known) return 0L to 1L
        val numerator = stats.plays.toLong() -
            stats.interruptions.toLong() -
            2L * stats.failures.toLong()
        return numerator to stats.observations.toLong()
    }
}
