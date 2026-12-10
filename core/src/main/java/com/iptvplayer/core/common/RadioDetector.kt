package com.iptvplayer.core.common

/**
 * Decides whether a stream is radio, i.e. audio the viewer expects to keep
 * hearing with the screen off.
 *
 * The playlist rarely says it: some mark the group or the name ("Radio",
 * "Music"), others only serve an audio extension. A video extension always
 * wins over a "radio" label, so a music TV channel is not treated as radio.
 */
object RadioDetector {

    private val RADIO_WORD = Regex("""(?i)\bradio\b""")

    private val AUDIO_EXTENSIONS = setOf("mp3", "aac", "ogg", "opus", "m4a", "flac", "wav")

    fun isRadio(name: String, group: String?, url: String): Boolean {
        val extension = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()
        val labelled = RADIO_WORD.containsMatchIn(name) || RADIO_WORD.containsMatchIn(group.orEmpty())
        return labelled || extension in AUDIO_EXTENSIONS
    }
}
