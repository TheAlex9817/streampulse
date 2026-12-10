package com.iptvplayer.core.player

import androidx.media3.common.C
import androidx.media3.common.ColorInfo

/**
 * The dynamic range a stream declares, for the info panel.
 *
 * It reads the colour description the decoder negotiated: PQ (ST 2084) is
 * HDR10, HLG is HLG, and everything else is SDR. Dolby Vision is not described
 * here by the format, so it is not guessed.
 */
object HdrFormat {

    const val SDR = "SDR"
    const val HDR10 = "HDR10"
    const val HLG = "HLG"

    fun label(colorInfo: ColorInfo?): String = when {
        colorInfo == null -> SDR
        colorInfo.colorTransfer == C.COLOR_TRANSFER_ST2084 -> HDR10
        colorInfo.colorTransfer == C.COLOR_TRANSFER_HLG -> HLG
        colorInfo.hdrStaticInfo != null -> HDR10
        else -> SDR
    }

    fun isHdr(colorInfo: ColorInfo?): Boolean = label(colorInfo) != SDR
}
