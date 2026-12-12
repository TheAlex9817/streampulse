package com.iptvplayer.core.common

/**
 * Decides whether a stream is radio, i.e. audio the viewer expects to keep
 * hearing with the screen off.
 *
 * The playlist rarely says it: some mark the group or the name ("Radio",
 * "Music"), others only serve an audio extension. A container that cannot carry
 * radio (an MP4, an MKV) wins over the label, so a music TV channel is not
 * treated as radio; HLS and MPEG-TS carry audio-only stations too, so there the
 * label decides.
 */
object RadioDetector {

    private val RADIO_WORD = Regex("""(?i)\bradio\b""")

    private val AUDIO_EXTENSIONS = setOf("mp3", "aac", "ogg", "opus", "m4a", "flac", "wav")

    /**
     * Containers that only exist for video. `.m3u8` and `.ts` are absent on
     * purpose: plenty of radio stations are served as HLS or MPEG-TS, and
     * treating those as video would keep the screen on for an audio stream.
     */
    private val VIDEO_CONTAINERS = setOf(
        "mp4", "mkv", "mov", "avi", "webm", "flv", "wmv", "m4v", "mpg", "mpeg", "3gp",
    )

    fun isRadio(name: String, group: String?, url: String): Boolean {
        val extension = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()
        if (extension in VIDEO_CONTAINERS) return false
        val labelled = RADIO_WORD.containsMatchIn(name) || RADIO_WORD.containsMatchIn(group.orEmpty())
        return labelled || extension in AUDIO_EXTENSIONS
    }
}
