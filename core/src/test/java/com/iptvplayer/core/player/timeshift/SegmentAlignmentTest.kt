package com.iptvplayer.core.player.timeshift

import org.junit.Assert.assertEquals
import org.junit.Test

/** Every cut segment is a whole number of MPEG-TS packets. */
class SegmentAlignmentTest {

    @Test
    fun `keyframe aligned segments stay on 188-byte packet boundaries`() {
        val frames = listOf(
            TsFixture.Frame(pts = 0, keyframe = true),
            TsFixture.Frame(pts = 90_000, keyframe = false),
            TsFixture.Frame(pts = 180_000, keyframe = true),
            TsFixture.Frame(pts = 270_000, keyframe = false),
        )
        val out = ArrayList<CutSegment>()
        val cutter = SegmentCutter(targetSeconds = 2.0)
        val stream = TsFixture.stream(frames)
        cutter.feed(stream) { out += it }
        cutter.flush { out += it }
        assert(out.isNotEmpty())
        assertEquals(TsFixture.PMT_PID, TsFixture.packetPid(out.first().bytes, 1))
        assertEquals(0, out.first().bytes.size % SegmentCutter.TS_PACKET_BYTES)
    }
}
