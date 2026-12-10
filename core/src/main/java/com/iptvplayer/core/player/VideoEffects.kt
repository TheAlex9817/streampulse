package com.iptvplayer.core.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.ConvolutionFunction1D
import androidx.media3.effect.SeparableConvolution

/**
 * A mild unsharp mask, applied on both axes after the Lanczos upscale.
 *
 * The kernel is separable and sums to 1, so the average brightness of the
 * picture does not change: `[-0.25, 1.5, -0.25]` boosts the centre and
 * subtracts its neighbours.
 */
@OptIn(UnstableApi::class)
internal class SharpenConvolution :
    SeparableConvolution(/* scaleWidth = */ 1f, /* scaleHeight = */ 1f) {

    override fun getConvolution(presentationTimeUs: Long): ConvolutionFunction1D = Kernel

    internal object Kernel : ConvolutionFunction1D {
        override fun domainStart(): Float = -1f

        override fun domainEnd(): Float = 1f

        override fun value(x: Float): Float = when (x) {
            -1f -> -0.25f
            0f -> 1.5f
            1f -> -0.25f
            else -> 0f
        }
    }
}
