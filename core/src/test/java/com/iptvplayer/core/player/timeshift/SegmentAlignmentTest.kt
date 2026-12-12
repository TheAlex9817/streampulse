package com.iptvplayer.core.player.timeshift

import org.junit.Assert.assertEquals
import org.junit.Test

/** Segments are a whole number of MPEG-TS packets. */
class SegmentAlignmentTest {

    @Test
    fun `the default segment size falls on a packet boundary`() {
        val aligned = alignedSegmentBytes(TimeshiftProxy.DEFAULT_SEGMENT_BYTES)
        // 524,288 = 2788.76 packets: rounding down keeps every cut inside a packet.
        assertEquals(0L, aligned % TimeshiftProxy.TS_PACKET_BYTES)
        assertEquals(524_144L, aligned)
    }

    @Test
    fun `an exact packet and a tiny request are still at least one packet`() {
        assertEquals(188L, alignedSegmentBytes(188))
        assertEquals(188L, alignedSegmentBytes(1))
        assertEquals(188L, alignedSegmentBytes(0))
    }
}
