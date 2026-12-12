package com.iptvplayer.core.common

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PcmDelayLineTest {

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun `silence comes first, then the delayed input`() {
        val line = PcmDelayLine(4)
        assertArrayEquals(bytes(0, 0, 0, 0, 1, 2), line.process(bytes(1, 2, 3, 4, 5, 6)))
    }

    @Test
    fun `the steady state is exactly the input, delayed`() {
        val line = PcmDelayLine(2)
        line.process(bytes(1, 2, 3, 4))
        assertArrayEquals(bytes(3, 4), line.process(bytes(5, 6)))
    }

    @Test
    fun `zero capacity is a passthrough`() {
        val line = PcmDelayLine(0)
        assertArrayEquals(bytes(7, 8, 9), line.process(bytes(7, 8, 9)))
    }

    @Test
    fun `the same delay can be written into a caller buffer`() {
        val line = PcmDelayLine(4)
        val out = ByteArray(6)
        line.processInto(bytes(1, 2, 3, 4, 5, 6), 6, out)
        assertArrayEquals(bytes(0, 0, 0, 0, 1, 2), out)
    }

    @Test
    fun `an offset leaves the bytes before it alone`() {
        val line = PcmDelayLine(2)
        val out = ByteArray(6) { 9 }
        line.processInto(bytes(1, 2, 3, 4), 4, out, offset = 2)
        assertArrayEquals(bytes(9, 9, 0, 0, 1, 2), out)
    }

    @Test
    fun `a partial length only reads that many bytes`() {
        val line = PcmDelayLine(2)
        assertEquals(3, line.process(bytes(1, 2, 3, 4, 5), length = 3).size)
    }
}
