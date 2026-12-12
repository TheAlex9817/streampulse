package com.iptvplayer.core.player

import androidx.media3.common.Format
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What the HUD and the catalogue call the stream's bitrate.
 *
 * The bandwidth estimate is how fast the bytes arrive — on the loopback proxy,
 * hundreds of Mbps — and showing it as the channel's cost is the "680 Mbps"
 * nonsense. Only a declared bitrate counts, and nothing is invented when there
 * is none.
 */
class StreamBitrateTest {

    private fun format(average: Int = Format.NO_VALUE) =
        Format.Builder().setAverageBitrate(average).build()

    @Test
    fun `the declared average bitrate wins`() {
        assertEquals(8_000_000L, declaredVideoBitrate(format(average = 8_000_000)))
    }

    @Test
    fun `nothing declared is zero, never an estimate`() {
        assertEquals(0L, declaredVideoBitrate(format()))
        assertEquals(0L, declaredVideoBitrate(null))
    }
}
