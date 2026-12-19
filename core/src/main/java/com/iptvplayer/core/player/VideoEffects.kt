package com.iptvplayer.core.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.ConvolutionFunction1D
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.LanczosResample
import androidx.media3.effect.SeparableConvolution
import androidx.media3.effect.SingleColorLut
import com.iptvplayer.core.data.prefs.ImagePreset
import kotlin.math.roundToInt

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

/**
 * The GL passes for one picture: the optional Lanczos upscale and sharpen,
 * then the colour preset.
 *
 * Every GlEffect is a pass, so a preset is exactly one 3D LUT effect, never a
 * chain of colour operations. Standard adds nothing.
 */
@OptIn(UnstableApi::class)
internal fun videoEffects(
    preset: ImagePreset,
    sharpening: Boolean,
    width: Int,
    height: Int,
): List<GlEffect> {
    val effects = ArrayList<GlEffect>(3)
    if (sharpening) {
        effects += LanczosResample.scaleToFit(width, height)
        effects += SharpenConvolution()
    }
    if (preset != ImagePreset.Standard) effects += ImagePresetLut(preset)
    return effects
}

/** One preset's colour cube as a single pass, built only when the GL context exists. */
@OptIn(UnstableApi::class)
internal class ImagePresetLut(private val preset: ImagePreset) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        SingleColorLut.createFromCube(preset.lutCube()!!).toGlShaderProgram(context, useHdr)
}

/** Edge of the 3D cube: 17 taps per channel is the usual LUT compromise. */
private const val LUT_SIZE = 17

/**
 * The 3D colour cube for this preset, indexed [red][green][blue] with ARGB
 * entries. Standard leaves the picture alone and has no cube.
 */
internal fun ImagePreset.lutCube(): Array<Array<IntArray>>? = when (this) {
    ImagePreset.Standard -> null
    ImagePreset.Sports -> gradeCube(saturation = 1.25f, contrast = 1.15f)
    ImagePreset.Vivid -> gradeCube(saturation = 1.45f, contrast = 1.05f)
    ImagePreset.Soft -> gradeCube(saturation = 0.90f, contrast = 0.85f, lift = 0.03f)
}

private fun gradeCube(saturation: Float, contrast: Float, lift: Float = 0f): Array<Array<IntArray>> {
    val last = LUT_SIZE - 1
    return Array(LUT_SIZE) { red ->
        Array(LUT_SIZE) { green ->
            IntArray(LUT_SIZE) { blue ->
                gradedArgb(
                    red = red.toFloat() / last,
                    green = green.toFloat() / last,
                    blue = blue.toFloat() / last,
                    saturation = saturation,
                    contrast = contrast,
                    lift = lift,
                )
            }
        }
    }
}

/** Saturation around the luma, then contrast around mid-grey, then a lift. */
private fun gradedArgb(
    red: Float,
    green: Float,
    blue: Float,
    saturation: Float,
    contrast: Float,
    lift: Float,
): Int {
    val luma = 0.2126f * red + 0.7152f * green + 0.0722f * blue
    fun channel(value: Float): Int =
        (((luma + (value - luma) * saturation - 0.5f) * contrast + 0.5f + lift) * 255f)
            .roundToInt()
            .coerceIn(0, 255)
    return (0xFF shl 24) or (channel(red) shl 16) or (channel(green) shl 8) or channel(blue)
}
