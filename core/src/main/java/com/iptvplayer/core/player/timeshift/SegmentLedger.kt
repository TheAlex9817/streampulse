package com.iptvplayer.core.player.timeshift

/**
 * The segment names one session's store has written.
 *
 * The store itself is keyed by the session id, so this ledger only ever tracks
 * names inside that session's own directory. Written on every published segment
 * by the copy thread, and read or cleared by
 * the caller thread when a session starts or stops. A plain `HashSet` here is
 * the same race the ring had: iterating it while the copy thread adds a name
 * throws `ConcurrentModificationException` and kills the process.
 */
internal class SegmentLedger {

    private val names = HashSet<String>()
    private val lock = Any()

    fun add(name: String) {
        synchronized(lock) { names.add(name) }
    }

    fun clear() {
        synchronized(lock) { names.clear() }
    }

    /** Drops [stale] names; returns the ones that were actually there. */
    fun remove(stale: Collection<String>): List<String> = synchronized(lock) {
        val present = stale.filter { names.remove(it) }
        present
    }

    /** The names that [keep] rejects, without touching the set. */
    fun stale(keep: (String) -> Boolean): List<String> = synchronized(lock) {
        names.filterNot(keep)
    }

    fun size(): Int = synchronized(lock) { names.size }
}
