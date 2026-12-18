@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package com.iptvplayer.core.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.iptvplayer.core.common.PcmDelayLine
import java.nio.ByteBuffer

/**
 * Delays PCM audio by [delayMs] to correct lip-sync.
 *
 * The delay is a byte ring buffer sized in whole frames, so channels stay
 * aligned. Only the encodings ExoPlayer commonly outputs are delayed; anything
 * else passes through untouched.
 */
@OptIn(UnstableApi::class)
class AudioDelayProcessor(private val delayMs: Int) : BaseAudioProcessor() {

    private var line: PcmDelayLine? = null

    // Reused across callbacks: the audio thread should not allocate once the
    // sink has settled on a buffer size.
    private var inputScratch = ByteArray(0)
    private var outputScratch = ByteArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val frameSize = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_8BIT -> inputAudioFormat.channelCount
            C.ENCODING_PCM_16BIT -> 2 * inputAudioFormat.channelCount
            C.ENCODING_PCM_FLOAT -> 4 * inputAudioFormat.channelCount
            else -> 0
        }
        val frames = inputAudioFormat.sampleRate * delayMs / 1000
        line = if (frameSize > 0 && frames > 0) PcmDelayLine(frames * frameSize) else null
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val length = inputBuffer.remaining()
        val output = replaceOutputBuffer(length)
        val delay = line
        if (delay == null) {
            output.put(inputBuffer)
        } else {
            if (inputScratch.size < length) {
                inputScratch = ByteArray(length)
                outputScratch = ByteArray(length)
            }
            inputBuffer.get(inputScratch, 0, length)
            delay.processInto(inputScratch, length, outputScratch)
            output.put(outputScratch, 0, length)
        }
        output.flip()
    }

    override fun onFlush() {
        line = null
    }
}

/**
 * Renderers that insert the given [AudioProcessor]s into the audio sink. Only
 * used when at least one stage is configured: the default path stays exactly
 * as before.
 */
@OptIn(UnstableApi::class)
class DelayRenderersFactory(
    context: Context,
    private val audioProcessors: Array<AudioProcessor>,
) : DefaultRenderersFactory(context) {

    /** The common case: one lip-sync delay. */
    constructor(context: Context, delayMs: Int) :
        this(context, arrayOf(AudioDelayProcessor(delayMs)))

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink = DefaultAudioSink.Builder(context)
        .setEnableFloatOutput(enableFloatOutput)
        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
        .setAudioProcessors(audioProcessors)
        .build()
}
