package com.iptvplayer.core.player.timeshift

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sliding window of the client-side timeshift, without files or a player. */
class TimeshiftRingTest {

    private fun segment(n: Long, bytes: Long = 1_000_000, seconds: Double = 2.0) =
        TimeshiftSegment(sequence = n, name = "seg_$n.ts", bytes = bytes, seconds = seconds)

    @Test
    fun `the ring keeps the newest segments inside its budget`() {
        val ring = TimeshiftRing(budgetBytes = 3_000_000, segmentSeconds = 2.0)
        repeat(5) { i -> ring.add(segment(i.toLong())) }
        assertEquals(3, ring.size)
        assertEquals(2L, ring.oldest()?.sequence)
        assertEquals(3_000_000, ring.totalBytes)
    }

    @Test
    fun `a segment bigger than the budget still keeps a window`() {
        val ring = TimeshiftRing(budgetBytes = 1_000_000, segmentSeconds = 2.0)
        repeat(5) { i -> ring.add(segment(i.toLong(), bytes = 4_000_000)) }
        // Never below two: a one-segment window cannot be moved in.
        assertEquals(2, ring.size)
    }

    @Test
    fun `the playlist is a live window without an end list`() {
        val ring = TimeshiftRing(budgetBytes = 10_000_000, segmentSeconds = 2.0)
        repeat(4) { i -> ring.add(segment(i.toLong())) }
        val playlist = ring.playlist()
        assertTrue(playlist.startsWith("#EXTM3U"))
        assertTrue(playlist.contains("#EXT-X-TARGETDURATION:2"))
        assertTrue(playlist.contains("#EXT-X-MEDIA-SEQUENCE:0"))
        assertTrue(playlist.contains("#EXTINF:2.000,"))
        assertFalse("a live window must not be closed", playlist.contains("#EXT-X-ENDLIST"))
    }

    @Test
    fun `three segments are the minimum for a movable window`() {
        val ring = TimeshiftRing(budgetBytes = 10_000_000, segmentSeconds = 2.0)
        ring.add(segment(0))
        ring.add(segment(1))
        assertFalse(ring.ready)
        ring.add(segment(2))
        assertTrue(ring.ready)
    }

    @Test
    fun `the target duration follows the real chunks`() {
        // A channel that delivers a chunk every five seconds must declare five,
        // not the two the segment size suggested.
        val ring = TimeshiftRing(budgetBytes = 10_000_000, segmentSeconds = 2.0)
        ring.add(segment(0, seconds = 5.0))
        ring.add(segment(1, seconds = 5.0))
        assertTrue(ring.playlist().contains("#EXT-X-TARGETDURATION:5"))
    }

    @Test
    fun `the same sequence never lands twice`() {
        val ring = TimeshiftRing(budgetBytes = 10_000_000, segmentSeconds = 2.0)
        ring.add(segment(7))
        ring.add(segment(7))
        assertEquals(1, ring.size)
    }

    @Test
    fun `the target duration never shrinks when a long segment leaves the window`() {
        // RFC 8216: the value must stay stable while a playlist is live. A client
        // that saw 5 and then 1 rejects the reload.
        val ring = TimeshiftRing(budgetBytes = 3_000L, segmentSeconds = 1.0)
        ring.add(segment(0, bytes = 1_000, seconds = 5.0))
        ring.add(segment(1, bytes = 1_000, seconds = 1.0))
        ring.add(segment(2, bytes = 1_000, seconds = 1.0))
        ring.add(segment(3, bytes = 1_000, seconds = 1.0))
        assertTrue(ring.playlist().contains("#EXT-X-TARGETDURATION:5"))
    }

    @Test
    fun `a closed window ends the playlist`() {
        val ring = TimeshiftRing(budgetBytes = 10_000_000, segmentSeconds = 1.0)
        repeat(3) { ring.add(segment(it.toLong())) }
        assertFalse(ring.playlist().contains("#EXT-X-ENDLIST"))
        assertTrue(ring.playlist(closed = true).contains("#EXT-X-ENDLIST"))
    }
}
