package com.iptvplayer.core.common

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * The live-only audio stages the viewer can turn on.
 *
 * Both default to off: with neither on the player never inserts a processor,
 * so the stock audio path (and the existing lip-sync delay) is untouched. When
 * they are on they only run for live streams; a movie or an episode passes
 * through unchanged.
 */
data class LiveAudioOptions(
    val volumeLeveling: Boolean = false,
    val dialogueEnhancement: Boolean = false,
) {
    val isActive: Boolean get() = volumeLeveling || dialogueEnhancement
}

/**
 * Interleaved float PCM conditioning for live TV.
 *
 * One instance belongs to one audio format and one playback; [reset] puts it
 * back at the start when the stream changes, so zapping to the next channel
 * begins from unity gain instead of the previous channel's level.
 */
class LiveAudioDsp(
    options: LiveAudioOptions,
    sampleRate: Int,
    private val channelCount: Int,
) {
    private val leveler =
        if (options.volumeLeveling) VolumeLeveler(sampleRate, channelCount) else null
    private val enhancer =
        if (options.dialogueEnhancement) DialogueEnhancer(sampleRate, channelCount) else null

    /**
     * Processes [frames] frames of interleaved samples in place.
     *
     * Every stage is bounded on its own, but their sum could still exceed full
     * scale, so one soft limiter closes the chain: a loud ad after a quiet
     * channel gets quieter, never distorted into a hard clip.
     */
    fun process(samples: FloatArray, frames: Int) {
        if (leveler == null && enhancer == null) return
        leveler?.process(samples, frames)
        enhancer?.process(samples, frames)
        val count = frames * channelCount
        for (i in 0 until count) samples[i] = softLimit(samples[i])
    }

    fun reset() {
        leveler?.reset()
        enhancer?.reset()
    }
}

/** Peak above which the output is softly compressed instead of clipped. */
private const val LIMIT_KNEE = 0.8f

/**
 * Bounded soft limiter: transparent below the knee, asymptotic to full scale
 * above it. The slope is continuous at the knee, so it does not add a click.
 */
internal fun softLimit(sample: Float): Float {
    val magnitude = abs(sample)
    if (magnitude <= LIMIT_KNEE) return sample
    val shaped = LIMIT_KNEE + (1f - LIMIT_KNEE) * tanh((magnitude - LIMIT_KNEE) / (1f - LIMIT_KNEE))
    return if (sample < 0f) -shaped else shaped
}

/**
 * A bounded automatic gain control.
 *
 * It follows the mean square of the signal and moves one gain toward
 * [targetRms]: down quickly when the stream gets loud (an ad, an explosion),
 * back up slowly when it gets quiet. Envelope and gain are both one-pole
 * smoothed, so a cut or a channel change never steps the volume, and the gain
 * is clamped so near-silence is not amplified into noise.
 */
internal class VolumeLeveler(
    private val sampleRate: Int,
    private val channelCount: Int,
    private val targetRms: Float = 0.12f,
    private val maxGain: Float = 4f,
    private val minGain: Float = 0.25f,
) {
    private val envelopeCoefficient = coefficient(ENVELOPE_MS)
    private val attackCoefficient = coefficient(ATTACK_MS)
    private val releaseCoefficient = coefficient(RELEASE_MS)

    /** Mean square of the recent signal. */
    private var envelope = 0f

    /** Linear multiplier applied to every sample. */
    private var gain = 1f

    fun process(samples: FloatArray, frames: Int) {
        for (frame in 0 until frames) {
            val start = frame * channelCount
            var power = 0f
            for (channel in 0 until channelCount) {
                val sample = samples[start + channel]
                power += sample * sample
            }
            power /= channelCount
            envelope += (power - envelope) * envelopeCoefficient
            val rms = sqrt(envelope)
            // Near silence holds the gain: a muted channel has no level to match.
            val desired =
                if (rms < SILENCE_RMS) gain else (targetRms / rms).coerceIn(minGain, maxGain)
            val coefficient = if (desired < gain) attackCoefficient else releaseCoefficient
            gain += (desired - gain) * coefficient
            for (channel in 0 until channelCount) {
                samples[start + channel] *= gain
            }
        }
    }

    fun reset() {
        envelope = 0f
        gain = 1f
    }

    private fun coefficient(milliseconds: Float): Float =
        1f - exp(-1f / (sampleRate * milliseconds / 1000f))

    private companion object {
        const val ENVELOPE_MS = 200f
        const val ATTACK_MS = 60f
        const val RELEASE_MS = 1200f
        const val SILENCE_RMS = 1e-4f
    }
}

/**
 * Speech emphasis for live TV: a gentle presence peak on every channel and, on
 * stereo, a bounded mid/side tilt so centred dialogue comes forward without
 * collapsing music into mono.
 */
internal class DialogueEnhancer(
    sampleRate: Int,
    private val channelCount: Int,
) {
    private val presence = Array(channelCount) { PresenceFilter(sampleRate) }

    fun process(samples: FloatArray, frames: Int) {
        for (frame in 0 until frames) {
            val start = frame * channelCount
            for (channel in 0 until channelCount) {
                samples[start + channel] = presence[channel].process(samples[start + channel])
            }
            if (channelCount == 2) {
                val mid = (samples[start] + samples[start + 1]) * 0.5f
                val side = (samples[start] - samples[start + 1]) * 0.5f
                val boostedMid = mid * MID_GAIN
                val tamedSide = side * SIDE_GAIN
                samples[start] = boostedMid + tamedSide
                samples[start + 1] = boostedMid - tamedSide
            }
        }
    }

    fun reset() {
        presence.forEach { it.reset() }
    }

    private companion object {
        /** ~ +2 dB of the centre, where dialogue sits. */
        const val MID_GAIN = 1.25f

        /** ~ -2 dB of the edges, which mostly carry music and effects. */
        const val SIDE_GAIN = 0.8f
    }
}

/**
 * One peaking biquad (RBJ cookbook) around the speech presence band. It is the
 * only filter in the chain, so it stays cheap and cannot ring forever.
 */
private class PresenceFilter(sampleRate: Int) {
    private val b0: Float
    private val b1: Float
    private val b2: Float
    private val a1: Float
    private val a2: Float

    private var x1 = 0f
    private var x2 = 0f
    private var y1 = 0f
    private var y2 = 0f

    init {
        val frequency = min(PRESENCE_HZ, sampleRate * 0.4f)
        val omega = 2.0 * Math.PI * frequency / sampleRate
        val alpha = sin(omega) / (2.0 * PRESENCE_Q)
        val cosOmega = cos(omega)
        val amplitude = 10.0.pow(PRESENCE_DB / 40.0)
        val a0 = 1.0 + alpha / amplitude
        b0 = ((1.0 + alpha * amplitude) / a0).toFloat()
        b1 = ((-2.0 * cosOmega) / a0).toFloat()
        b2 = ((1.0 - alpha * amplitude) / a0).toFloat()
        a1 = ((-2.0 * cosOmega) / a0).toFloat()
        a2 = ((1.0 - alpha / amplitude) / a0).toFloat()
    }

    fun process(input: Float): Float {
        val output = b0 * input + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1
        x1 = input
        y2 = y1
        y1 = output
        return output
    }

    fun reset() {
        x1 = 0f
        x2 = 0f
        y1 = 0f
        y2 = 0f
    }

    private companion object {
        const val PRESENCE_HZ = 2_000f
        const val PRESENCE_Q = 0.9
        const val PRESENCE_DB = 4.0
    }
}
