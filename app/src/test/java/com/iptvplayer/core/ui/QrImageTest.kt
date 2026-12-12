package com.iptvplayer.core.ui

import android.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The phone handoff draws a QR the viewer scans from the sofa: it has to be a
 * real bitmap, with a white quiet zone and enough dark modules to read.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QrImageTest {

    private fun darkPixels(bitmap: android.graphics.Bitmap): Int {
        var dark = 0
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                if (bitmap.getPixel(x, y) == Color.BLACK) dark++
            }
        }
        return dark
    }

    @Test
    fun `the code is a square of the requested size`() {
        val bitmap = qrBitmap("http://192.168.1.10:8080/e?t=abc", 260.dp)
        assertEquals(260, bitmap.width)
        assertEquals(260, bitmap.height)
    }

    @Test
    fun `the corners are the quiet zone and the modules are dark`() {
        val bitmap = qrBitmap("http://192.168.1.10:8080/e?t=abc", 260.dp)

        assertEquals(Color.WHITE, bitmap.getPixel(0, 0))
        assertEquals(Color.WHITE, bitmap.getPixel(bitmap.width - 1, bitmap.height - 1))
        assertTrue("the code itself must have dark modules", darkPixels(bitmap) > 100)
    }

    @Test
    fun `a size too small to scan is clamped`() {
        // 10 px cannot hold a QR; the builder refuses to draw an unreadable one.
        assertEquals(64, qrBitmap("x", 10.dp).width)
    }
}
