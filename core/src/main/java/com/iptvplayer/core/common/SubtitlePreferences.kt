package com.iptvplayer.core.common

/** Subtitle text colour, stored as an ARGB literal so it needs no Android. */
enum class SubtitleColor(val argb: Long) {
    White(0xFFFFFFFF),
    Yellow(0xFFFFFF00),
    Cyan(0xFF00FFFF),
    Green(0xFF00FF00),
}

/** How the subtitle text is separated from the picture. */
enum class SubtitleEdge {
    Outline,
    Shadow,
    None,
}

/**
 * What a subtitle file name tells about its content: the language code it
 * carries ("Show.es.srt") and the MIME type the player needs.
 */
object SubtitleFile {

    private val NOT_A_LANGUAGE = setOf("hd", "sd", "fhd", "uhd", "4k", "sub", "srt", "vtt", "ass", "ssa")

    /** The last 2-3 letter token before the extension, e.g. "es" in "Show.es.srt". */
    fun languageFrom(name: String): String? {
        val token = name.substringBeforeLast('.')
            .split('.', '_', '-', ' ')
            .lastOrNull()
            ?.lowercase()
            ?: return null
        if (token.length !in 2..3 || !token.all { it.isLetter() }) return null
        if (token in NOT_A_LANGUAGE) return null
        return token
    }

    fun mimeType(name: String): String? = when (name.substringAfterLast('.', "").lowercase()) {
        "srt" -> "application/x-subrip"
        "vtt" -> "text/vtt"
        "ssa", "ass" -> "text/x-ssa"
        "sub" -> "text/plain"
        else -> null
    }
}
