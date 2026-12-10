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
    fun `a partial length only reads that many bytes`() {
        val line = PcmDelayLine(2)
        assertEquals(3, line.process(bytes(1, 2, 3, 4, 5), length = 3).size)
    }
}
