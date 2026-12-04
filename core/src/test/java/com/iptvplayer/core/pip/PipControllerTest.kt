package com.iptvplayer.core.pip

import org.junit.Assert.assertEquals
import org.junit.Test

class PipControllerTest {

    private fun ratio(numerator: Int, denominator: Int): Float =
        numerator.toFloat() / denominator

    @Test
    fun `16 by 9 is preserved`() {
        val (n, d) = PipController.aspectFraction(1920, 1080)
        assertEquals(16f / 9f, ratio(n, d), 0.01f)
    }

    @Test
    fun `portrait video is clamped to the platform minimum`() {
        val (n, d) = PipController.aspectFraction(1080, 3000)
        assertEquals(0.42f, ratio(n, d), 0.01f)
    }

    @Test
    fun `ultra-wide video is clamped to the platform maximum`() {
        val (n, d) = PipController.aspectFraction(5120, 1080)
        assertEquals(2.39f, ratio(n, d), 0.01f)
    }

    @Test
    fun `unknown video size falls back to 16 by 9`() {
        assertEquals(16 to 9, PipController.aspectFraction(0, 0))
    }
}
