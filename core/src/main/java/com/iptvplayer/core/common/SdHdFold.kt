package com.iptvplayer.core.common

import com.iptvplayer.core.data.model.Stream

/**
 * Finds standard-definition channels that duplicate an HD twin of the same
 * channel in the same category, so the list can hide the SD one.
 *
 * Names are compared after dropping a quality suffix ("HD", "FHD", "4K",
 * "1080p"...). Two different channels that share a prefix are not folded: the
 * base name has to match exactly.
 */
object SdHdFold {

    private val QUALITY = Regex("""(?i)\b(?:FHD|UHD|4K|HD|1080p?|720p?)\b""")
    private val SPACES = Regex("""\s+""")

    fun isHd(name: String): Boolean = QUALITY.containsMatchIn(name)

    fun baseName(name: String): String =
        QUALITY.replace(name, " ").trim().lowercase().let { SPACES.replace(it, " ") }

    /** Ids of the SD channels that have an HD twin in the same playlist and category. */
    fun idsToHide(streams: List<Stream>): List<Long> =
        streams
            .groupBy {
                // A name made only of a quality suffix ("HD") has no base to
                // match on; falling back to the full name avoids folding
                // unrelated channels together.
                val base = baseName(it.name).ifEmpty { it.name.trim().lowercase() }
                Triple(it.playlistId, it.categoryId, base)
            }
            .values
            .flatMap { group ->
                if (group.size < 2 || group.none { isHd(it.name) }) {
                    emptyList()
                } else {
                    group.filter { !isHd(it.name) }.map { it.id }
                }
            }
}
