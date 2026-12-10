package com.iptvplayer.core.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SharpenConvolutionTest {

    @Test
    fun `the kernel keeps the average brightness`() {
        val kernel = SharpenConvolution.Kernel
        val sum = kernel.value(-1f) + kernel.value(0f) + kernel.value(1f)
        assertEquals(1f, sum, 0.0001f)
    }

    @Test
    fun `the centre is boosted and the neighbours subtracted`() {
        val kernel = SharpenConvolution.Kernel
        assertEquals(1.5f, kernel.value(0f), 0.0001f)
        assertEquals(-0.25f, kernel.value(-1f), 0.0001f)
        assertEquals(-0.25f, kernel.value(1f), 0.0001f)
        assertEquals(0f, kernel.value(2f), 0.0001f)
    }

    @Test
    fun `the domain is one tap either side`() {
        assertEquals(-1f, SharpenConvolution.Kernel.domainStart(), 0.0001f)
        assertEquals(1f, SharpenConvolution.Kernel.domainEnd(), 0.0001f)
    }
}
