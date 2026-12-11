package com.iptvplayer.core.player.timeshift

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cut of the live stream into segments, without a network or a proxy. */
class SegmentCutterTest {

    private fun cut(input: ByteArray, segmentBytes: Int, chunk: Int): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        val cutter = SegmentCutter(segmentBytes)
        var offset = 0
        while (offset < input.size) {
            val length = minOf(chunk, input.size - offset)
            cutter.feed(input.copyOfRange(offset, offset + length), length) { out += it }
            offset += length
        }
        cutter.flush { out += it }
        return out
    }

    @Test
    fun `the segments reassemble the stream byte for byte`() {
        val input = ByteArray(1_000) { (it % 251).toByte() }
        val segments = cut(input, segmentBytes = 188, chunk = 64)
        assertArrayEquals(input, segments.reduce { a, b -> a + b })
    }

    @Test
    fun `every segment but the last is exactly one segment`() {
        val segments = cut(ByteArray(1_000), segmentBytes = 300, chunk = 128)
        assertEquals(listOf(300, 300, 300, 100), segments.map { it.size })
    }

    @Test
    fun `a chunk bigger than a segment is cut in one pass`() {
        val segments = cut(ByteArray(1_000), segmentBytes = 100, chunk = 1_000)
        assertEquals(10, segments.size)
        assertTrue(segments.all { it.size == 100 })
    }

    @Test
    fun `an exact multiple leaves no empty tail`() {
        val segments = cut(ByteArray(900), segmentBytes = 300, chunk = 100)
        assertEquals(3, segments.size)
        assertEquals(300, segments.last().size)
    }

    @Test
    fun `flushing an empty cutter emits nothing`() {
        val out = ArrayList<ByteArray>()
        SegmentCutter(512).flush { out += it }
        assertTrue(out.isEmpty())
    }
}
