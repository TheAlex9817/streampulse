package com.iptvplayer.core.ui.catalog

import com.iptvplayer.core.data.model.Stream

/**
 * Which posters a scroll still has to resolve.
 *
 * The grid emits the whole loaded list on every page, so without this the
 * ViewModel re-queried the database for every item it had already seen: page N
 * scanned N × page-size rows. It also grows with the catalogue, so it is bounded
 * and simply starts again when the bound is reached — a re-resolve is harmless,
 * a set that never stops growing is not.
 */
internal class ArtworkQueue(private val limit: Int = 50_000) {

    private val handled = HashSet<Long>()

    /** The items in [streams] that were never claimed, marking them as claimed. */
    fun claim(streams: List<Stream>): List<Stream> {
        if (streams.isEmpty()) return emptyList()
        // Forget before filtering, or a full queue would reject every item for
        // ever: the clear has to happen on the way in, not on the way out.
        if (handled.size >= limit) handled.clear()
        val fresh = streams.filterNot { it.id in handled }
        if (fresh.isEmpty()) return emptyList()
        handled += fresh.map { it.id }
        return fresh
    }
}
