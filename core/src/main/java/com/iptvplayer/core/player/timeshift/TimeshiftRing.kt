package com.iptvplayer.core.player.timeshift

import kotlin.math.ceil

/** One chunk of what has already been received from a live channel. */
data class TimeshiftSegment(
    /** Monotonic sequence number; also the media sequence of the playlist. */
    val sequence: Long,
    val name: String,
    val bytes: Long,
    val seconds: Double,
)

/**
 * The sliding window of a client-side timeshift.
 *
 * The live stream is tee-ed into segments as it arrives; this class decides what
 * the player can still reach. It is deliberately pure — no files, no player — so
 * the eviction and the playlist it renders can be tested without a device.
 */
class TimeshiftRing(
    private val budgetBytes: Long,
    private val segmentSeconds: Double,
) {
    // Mutated by the thread that copies the stream and read by every loopback
    // request, so every access goes through the same lock. Without it the
    // playlist render throws ConcurrentModificationException while a segment
    // is being appended, which kills the process.
    private val segments = ArrayDeque<TimeshiftSegment>()
    private var bytesInRing = 0L

    // The longest chunk this ring ever published. The HLS target duration must
    // not shrink while a client holds the playlist: it saw a 5 and would reject
    // a reload that says 1.
    private var longest = 0.0

    val size: Int get() = synchronized(segments) { segments.size }

    val totalBytes: Long get() = synchronized(segments) { bytesInRing }

    /** True once there is enough for a player to open the playlist. */
    val ready: Boolean get() = synchronized(segments) { segments.size >= MIN_SEGMENTS }

    /**
     * Appends [segment] and performs the one eviction pass for this publish.
     * Returns the segments that fell out so the session can retire their files
     * in the same pass, instead of launching a cleanup coroutine per segment.
     */
    fun add(segment: TimeshiftSegment): List<TimeshiftSegment> = synchronized(segments) {
        if (segments.any { it.sequence == segment.sequence }) return emptyList()
        if (segment.seconds > longest) longest = segment.seconds
        segments.addLast(segment)
        bytesInRing += segment.bytes
        evictLocked()
    }

    /**
     * Drops the oldest segments until the ring fits its budget.
     *
     * Two are always kept: a playlist with a single segment leaves the player
     * nothing to seek within, and dropping everything on a big stream would
     * make the window flicker to nothing.
     */
    fun evict(): List<TimeshiftSegment> = synchronized(segments) { evictLocked() }

    private fun evictLocked(): List<TimeshiftSegment> {
        var evicted: MutableList<TimeshiftSegment>? = null
        while (bytesInRing > budgetBytes && segments.size > 2) {
            val dropped = segments.removeFirst()
            bytesInRing -= dropped.bytes
            if (evicted == null) evicted = ArrayList()
            evicted.add(dropped)
        }
        return evicted ?: emptyList()
    }

    fun oldest(): TimeshiftSegment? = synchronized(segments) { segments.firstOrNull() }

    fun all(): List<TimeshiftSegment> = synchronized(segments) { segments.toList() }

    /**
     * The HLS playlist a player reads.
     *
     * [closed] marks the window as finished: the upstream is gone, so the player
     * plays out what is left and stops at the edge instead of buffering forever
     * against a live edge that no longer moves.
     */
    fun playlist(closed: Boolean = false): String = synchronized(segments) {
        val first = segments.first()
        return buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-VERSION:3")
            // The longest chunk really published, not a fixed guess: on a channel
            // of another bitrate a fixed value makes the window lie about its
            // length and the scrub bar drift.
            val target = longest.coerceAtLeast(segmentSeconds)
            appendLine("#EXT-X-TARGETDURATION:${ceil(target).toInt()}")
            appendLine("#EXT-X-MEDIA-SEQUENCE:${first.sequence}")
            segments.forEach { segment ->
                appendLine("#EXTINF:${"%.3f".format(java.util.Locale.US, segment.seconds)},")
                appendLine(segment.name)
            }
            if (closed) appendLine("#EXT-X-ENDLIST")
        }
    }

    companion object {
        /** Below this a player would open a window it cannot move in. */
        const val MIN_SEGMENTS = 3
    }
}
