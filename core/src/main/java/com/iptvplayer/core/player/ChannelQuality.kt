package com.iptvplayer.core.player

import java.util.Locale

/**
 * Turns the player's measurements into something the viewer can compare.
 *
 * The badge answers "which of these two channels looks better" without opening
 * them: taller picture first, then more bits. The bitrate is what the stream
 * actually delivered on this device, which is the number that matters when the
 * provider advertises something else.
 */
object ChannelQuality {

    /** Ceiling above which a measurement is certainly not the stream. */
    private const val MAX_PLAUSIBLE_BPS = 160_000_000L

    /** True when the new sample is a better picture than the stored one. */
    fun better(
        newWidth: Int,
        newHeight: Int,
        newBitrate: Long,
        oldWidth: Int,
        oldHeight: Int,
        oldBitrate: Long,
    ): Boolean = when {
        newHeight != oldHeight -> newHeight > oldHeight
        newWidth != oldWidth -> newWidth > oldWidth
        else -> newBitrate > oldBitrate
    }

    /**
     * A guess from the channel name, for the channels nobody has watched yet.
     *
     * Providers put FHD, UHD or SD in the name and mostly tell the truth, so
     * this fills the list on day one. It is matched token by token: "HDR" and
     * "FHD" must not count as plain "HD".
     */
    fun estimate(name: String): String? {
        // Scan tokens in place instead of split(Regex(...)), which allocated a
        // regex, a token list and every token string for each visible row.
        val upper = name.uppercase(Locale.ROOT)
        var has4k = false
        var has1080 = false
        var has720 = false
        var has480 = false
        var i = 0
        val n = upper.length
        while (i < n) {
            while (i < n && !isTokenChar(upper[i])) i++
            val start = i
            while (i < n && isTokenChar(upper[i])) i++
            when (i - start) {
                2 -> when {
                    upper.regionMatches(start, "4K", 0, 2) -> has4k = true
                    upper.regionMatches(start, "HD", 0, 2) -> has720 = true
                    upper.regionMatches(start, "SD", 0, 2) -> has480 = true
                }
                3 -> when {
                    upper.regionMatches(start, "UHD", 0, 3) -> has4k = true
                    upper.regionMatches(start, "FHD", 0, 3) -> has1080 = true
                    upper.regionMatches(start, "720", 0, 3) -> has720 = true
                    upper.regionMatches(start, "480", 0, 3) -> has480 = true
                }
                4 -> when {
                    upper.regionMatches(start, "1080", 0, 4) -> has1080 = true
                    upper.regionMatches(start, "720P", 0, 4) -> has720 = true
                    upper.regionMatches(start, "480P", 0, 4) -> has480 = true
                }
                5 -> if (upper.regionMatches(start, "1080P", 0, 5)) has1080 = true
            }
        }
        return when {
            has4k -> "4K"
            has1080 -> "1080p"
            has720 -> "720p"
            has480 -> "480p"
            else -> null
        }
    }

    private fun isTokenChar(c: Char): Boolean = c in 'A'..'Z' || c in '0'..'9'

    /**
     * "1080p · 8.2 Mbps", or null when the player has no resolution yet.
     * A declared bitrate of 0 (common on MPEG-TS) still gets the resolution.
     */
    fun label(width: Int, height: Int, bitrateBps: Long): String? {
        if (width <= 0 || height <= 0) return null
        val resolution = when {
            height >= 2160 -> "4K"
            height >= 1080 -> "1080p"
            height >= 720 -> "720p"
            height >= 576 -> "576p"
            height >= 480 -> "480p"
            else -> "${height}p"
        }
        val mbps = bitrateBps / 1_000_000.0
        // No channel delivers 160 Mbps: a sample above that is a measurement of
        // the loopback or the disk, and showing it is worse than showing none.
        return if (mbps >= 0.1 && bitrateBps <= MAX_PLAUSIBLE_BPS) {
            "%s · %s Mbps".format(Locale.US, resolution, "%.1f".format(Locale.US, mbps))
        } else {
            resolution
        }
    }
}
