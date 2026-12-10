package com.iptvplayer.core.player

import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HdrFormatTest {

    private fun info(transfer: Int, staticHdr: ByteArray? = null) = ColorInfo.Builder()
        .setColorSpace(C.COLOR_SPACE_BT2020)
        .setColorTransfer(transfer)
        .setColorRange(C.COLOR_RANGE_LIMITED)
        .setHdrStaticInfo(staticHdr)
        .setLumaBitdepth(10)
        .setChromaBitdepth(10)
        .build()

    @Test
    fun `no colour info is sdr`() {
        assertEquals(HdrFormat.SDR, HdrFormat.label(null))
    }

    @Test
    fun `pq is hdr10`() {
        assertEquals(HdrFormat.HDR10, HdrFormat.label(info(C.COLOR_TRANSFER_ST2084)))
    }

    @Test
    fun `hlg is hlg`() {
        assertEquals(HdrFormat.HLG, HdrFormat.label(info(C.COLOR_TRANSFER_HLG)))
        assertTrue(HdrFormat.isHdr(info(C.COLOR_TRANSFER_HLG)))
    }

    @Test
    fun `static metadata without pq is still hdr`() {
        assertEquals(HdrFormat.HDR10, HdrFormat.label(info(C.COLOR_TRANSFER_SDR, ByteArray(4))))
    }

    @Test
    fun `sdr transfer is sdr`() {
        assertEquals(HdrFormat.SDR, HdrFormat.label(info(C.COLOR_TRANSFER_SDR)))
        assertFalse(HdrFormat.isHdr(info(C.COLOR_TRANSFER_SDR)))
    }
}
