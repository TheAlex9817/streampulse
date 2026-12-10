package com.iptvplayer.core.common

/**
 * One text field carries every guide source of a playlist: the user can type
 * or paste several URLs separated by commas or newlines.
 */
object EpgSources {

    fun parse(raw: String?): List<String> =
        raw.orEmpty()
            .split('\n', '\r', ',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    /** What the edit field shows: every source, one per line. */
    fun join(sources: List<String>): String = sources.joinToString("\n")
}
