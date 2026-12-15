package com.iptvplayer.core.player.timeshift

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Random-access cut points and PTS-derived durations. */
class SegmentCutterTest {

    private fun cut(input: ByteArray, chunk: Int, targetSeconds: Double = 2.0): List<CutSegment> {
        val out = ArrayList<CutSegment>()
        val cutter = SegmentCutter(targetSeconds = targetSeconds)
        var offset = 0
        while (offset < input.size) {
            val length = minOf(chunk, input.size - offset)
            cutter.feed(input.copyOfRange(offset, offset + length), length) { out += it }
            offset += length
        }
        cutter.flush { out += it }
        return out
    }

    private val h264Frames = listOf(
        TsFixture.Frame(pts = 0, keyframe = true),
        TsFixture.Frame(pts = 45_000, keyframe = false),
        TsFixture.Frame(pts = 90_000, keyframe = false),
        TsFixture.Frame(pts = 180_000, keyframe = true),
        TsFixture.Frame(pts = 225_000, keyframe = false),
        TsFixture.Frame(pts = 360_000, keyframe = true),
        TsFixture.Frame(pts = 405_000, keyframe = false),
    )

    @Test
    fun `segments start at an IDR with PAT and PMT and derive EXTINF from PTS`() {
        val stream = TsFixture.stream(h264Frames)
        val segments = cut(stream, chunk = 97)

        assertEquals(3, segments.size)
        assertEquals(2.0, segments[0].seconds, 0.001)
        assertEquals(2.0, segments[1].seconds, 0.001)
        assertEquals(0.5, segments[2].seconds, 0.001)

        assertEquals(0L, TsFixture.packetPid(segments[0].bytes, 0).toLong())
        assertEquals(TsFixture.PMT_PID.toLong(), TsFixture.packetPid(segments[0].bytes, 1).toLong())
        assertEquals(TsFixture.VIDEO_PID.toLong(), TsFixture.packetPid(segments[0].bytes, 2).toLong())
        assertTrue(TsFixture.packetPusi(segments[0].bytes, 2))
        assertEquals(0L, TsFixture.packetPts(segments[0].bytes, 2))
        assertTrue("segment 0 begins with an IDR slice", segments[0].bytes.containsBytes(byteArrayOf(0, 0, 0, 1, 0x65)))

        // Every cut segment was prefixed with its own PAT/PMT and begins at the
        // next keyframe, never in the middle of a GOP.
        assertEquals(180_000L, TsFixture.packetPts(segments[1].bytes, 2))
        assertEquals(360_000L, TsFixture.packetPts(segments[2].bytes, 2))
        assertTrue(segments[1].bytes.containsBytes(byteArrayOf(0, 0, 0, 1, 0x65)))
        assertTrue(segments[2].bytes.containsBytes(byteArrayOf(0, 0, 0, 1, 0x65)))
    }

    @Test
    fun `chunk boundaries do not change the keyframe cuts`() {
        val stream = TsFixture.stream(h264Frames)
        val whole = cut(stream, chunk = stream.size).map { it.bytes.toList() to it.seconds }
        val ragged = cut(stream, chunk = 50).map { it.bytes.toList() to it.seconds }
        assertEquals(whole, ragged)
    }

    @Test
    fun `a long GOP is not cut between keyframes`() {
        val frames = listOf(
            TsFixture.Frame(pts = 0, keyframe = true),
            TsFixture.Frame(pts = 90_000, keyframe = false),
            TsFixture.Frame(pts = 225_000, keyframe = false),
            TsFixture.Frame(pts = 450_000, keyframe = true),
        )
        val segments = cut(TsFixture.stream(frames), chunk = 188)
        assertEquals(2, segments.size)
        assertEquals(5.0, segments[0].seconds, 0.001)
        assertTrue("a keyframe-only tail still gets a positive EXTINF", segments[1].seconds > 0.0)
        assertEquals(450_000L, TsFixture.packetPts(segments[1].bytes, 2))
    }

    @Test
    fun `an IDR that spans packets still marks the PES start as the cut`() {
        val frames = listOf(
            TsFixture.Frame(pts = 0, keyframe = true),
            TsFixture.Frame(pts = 90_000, keyframe = false),
            TsFixture.Frame(pts = 180_000, keyframe = true, splitNal = true),
        )
        val segments = cut(TsFixture.stream(frames), chunk = 188)
        assertEquals(2, segments.size)
        // The second segment starts with the split keyframe's PES, not a later packet.
        assertEquals(180_000L, TsFixture.packetPts(segments[1].bytes, 2))
        assertEquals(2.0, segments[0].seconds, 0.01)
    }

    @Test
    fun `HEVC cuts on IRAP samples only`() {
        val frames = listOf(
            TsFixture.Frame(pts = 0, keyframe = true),
            TsFixture.Frame(pts = 90_000, keyframe = false),
            TsFixture.Frame(pts = 180_000, keyframe = true),
        )
        val stream = TsFixture.stream(frames, codec = TsFixture.Codec.HEVC)
        val segments = cut(stream, chunk = 188)
        assertEquals(2, segments.size)
        assertEquals(2.0, segments[0].seconds, 0.001)
        // IRAP type 19 with HEVC NAL header 0x26 0x01.
        assertTrue(segments[0].bytes.containsBytes(byteArrayOf(0, 0, 0, 1, 0x26, 0x01)))
        assertTrue(segments[1].bytes.containsBytes(byteArrayOf(0, 0, 0, 1, 0x26, 0x01)))
    }

    @Test
    fun `PTS wrapping at 33 bits still gives the right duration`() {
        val start = (1L shl 33) - 90_000
        val frames = listOf(
            TsFixture.Frame(pts = start, keyframe = true),
            TsFixture.Frame(pts = start + 180_000, keyframe = true),
        )
        val segments = cut(TsFixture.stream(frames), chunk = 188)
        assertEquals(2, segments.size)
        assertEquals(2.0, segments[0].seconds, 0.001)
    }

    @Test
    fun `a non-TS stream falls back to fixed-size byte cuts`() {
        val input = ByteArray(1_000) { (it % 251).toByte() }
        val cutter = SegmentCutter(fallbackBytes = 300)
        val out = ArrayList<CutSegment>()
        var offset = 0
        while (offset < input.size) {
            val length = minOf(128, input.size - offset)
            cutter.feed(input.copyOfRange(offset, offset + length), length) { out += it }
            offset += length
        }
        cutter.flush { out += it }
        assertEquals(listOf(300, 300, 300, 100), out.map { it.bytes.size })
        assertArrayEquals(input, out.reduce { a, b -> CutSegment(a.bytes + b.bytes, a.seconds + b.seconds) }.bytes)
        assertTrue(out.all { it.seconds > 0.0 })
    }

    @Test
    fun `flushing an empty cutter emits nothing`() {
        val out = ArrayList<CutSegment>()
        SegmentCutter().flush { out += it }
        assertTrue(out.isEmpty())
    }
}
