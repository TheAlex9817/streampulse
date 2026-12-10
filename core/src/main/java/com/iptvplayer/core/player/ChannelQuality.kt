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
        val tokens = name.uppercase().split(Regex("[^A-Z0-9]+"))
        if (tokens.any { it == "4K" || it == "UHD" }) return "4K"
        if (tokens.any { it == "FHD" || it == "1080" || it == "1080P" }) return "1080p"
        if (tokens.any { it == "HD" || it == "720" || it == "720P" }) return "720p"
        if (tokens.any { it == "SD" || it == "480" || it == "480P" }) return "480p"
        return null
    }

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
        return if (mbps >= 0.1) {
            "%s · %s Mbps".format(Locale.US, resolution, "%.1f".format(Locale.US, mbps))
        } else {
            resolution
        }
    }
}
