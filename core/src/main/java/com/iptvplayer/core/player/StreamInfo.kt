package com.iptvplayer.core.player

import androidx.media3.common.Format

/**
 * What the player knows about the stream it is playing.
 *
 * The numbers come from the media formats the player negotiated, so they
 * describe what is actually being decoded and not what the provider claims.
 */
data class StreamInfo(
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val videoCodec: String? = null,
    val videoBitrate: Int = 0,
    val videoPeakBitrate: Int = 0,
    val audioCodec: String? = null,
    val audioChannels: Int = 0,
    val audioSampleRate: Int = 0,
    val audioLanguage: String? = null,
    val audioBitrate: Int = 0,
    val container: String? = null,
    /** Declared dynamic range: SDR, HDR10 or HLG. */
    val hdr: String? = null,
    /** The measured throughput of the stream, in bits per second. */
    val bitrate: Long = 0,
    /** The frame rate measured while playing, in frames per second. */
    val frameRate: Float = 0f,
) {
    /** The resolution as the viewer would say it, for example "1080p". */
    val resolutionLabel: String?
        get() = when {
            videoWidth <= 0 || videoHeight <= 0 -> null
            videoHeight >= 2000 -> "4K"
            videoHeight >= 1400 -> "1440p"
            videoHeight >= 1000 -> "1080p"
            videoHeight >= 700 -> "720p"
            videoHeight >= 500 -> "576p"
            else -> "${videoHeight}p"
        }
}

/** A friendly name for a media sample type, for example "video/avc" to "H.264". */
internal fun codecName(sampleMimeType: String?): String? = when (sampleMimeType) {
    null -> null
    "video/avc" -> "H.264"
    "video/avc1" -> "H.264"
    "video/hevc" -> "H.265"
    "video/h265" -> "H.265"
    "video/av01" -> "AV1"
    "video/vp9" -> "VP9"
    "video/vp8" -> "VP8"
    "video/mp4v" -> "MPEG-4"
    "video/mpeg2" -> "MPEG-2"
    "video/theora" -> "Theora"
    "audio/mp4a-latm" -> "AAC"
    "audio/mp4a-latm.2" -> "AAC"
    "audio/aac" -> "AAC"
    "audio/ac3" -> "AC-3"
    "audio/eac3" -> "E-AC-3"
    "audio/ac4" -> "AC-4"
    "audio/mpeg" -> "MP3"
    "audio/mpeg-h" -> "MP3"
    "audio/opus" -> "Opus"
    "audio/vorbis" -> "Vorbis"
    "audio/raw" -> "PCM"
    "audio/flac" -> "FLAC"
    "audio/amr-wb" -> "AMR"
    "application/x-subrip" -> "SubRip"
    "text/vtt" -> "WebVTT"
    else -> sampleMimeType.substringAfter('/').uppercase()
}

/** The container of a stream URL, for example "HLS" or "MPEG-TS". */
internal fun containerName(url: String?): String? {
    if (url.isNullOrBlank()) return null
    val path = url.substringBefore('?').substringBefore('#')
    return when (path.substringAfterLast('.', "").lowercase()) {
        "m3u8" -> "HLS"
        "ts" -> "MPEG-TS"
        "mp4" -> "MP4"
        "mkv" -> "Matroska"
        "webm" -> "WebM"
        "avi" -> "AVI"
        "flv" -> "FLV"
        else -> null
    }
}

/**
 * The bitrate the stream itself declares, or zero.
 *
 * Media3 fills `averageBitrate` when the manifest carries it; MPEG-TS often
 * declares nothing, and the bandwidth estimate is the speed of the connection
 * (on the timeshift proxy, the speed of loopback), which is not this number.
 */
internal fun declaredVideoBitrate(format: Format?): Long {
    val average = format?.averageBitrate?.takeIf { it > 0 }
    if (average != null) return average.toLong()
    val overall = format?.bitrate?.takeIf { it > 0 }
    return overall?.toLong() ?: 0L
}
