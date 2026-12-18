package com.iptvplayer.core.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.iptvplayer.core.common.LiveAudioDsp
import com.iptvplayer.core.common.LiveAudioOptions
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * Applies the live-only audio stages to decoded PCM.
 *
 * The player owns one instance for its whole life and reports every stream it
 * opens through [setLive]: a live channel runs the stages, a movie or an
 * episode passes through untouched, and the flush that comes with a channel
 * change resets the DSP to unity gain so the next channel starts level.
 *
 * Only the PCM encodings the sink commonly outputs are converted (8/16-bit and
 * float). Anything else, including compressed passthrough, is copied through
 * byte for byte.
 */
@OptIn(UnstableApi::class)
class LiveAudioProcessor(
    private val options: LiveAudioOptions,
) : BaseAudioProcessor() {

    /** What the player is playing right now; only a live stream runs the stages. */
    @Volatile
    private var live = false

    private var dsp: LiveAudioDsp? = null
    private var encoding = C.ENCODING_INVALID
    private var channelCount = 0
    private var samples = FloatArray(0)

    fun setLive(value: Boolean) {
        live = value
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        encoding = inputAudioFormat.encoding
        channelCount = inputAudioFormat.channelCount
        dsp = if (options.isActive && supports(encoding) && channelCount > 0) {
            LiveAudioDsp(options, inputAudioFormat.sampleRate, channelCount)
        } else {
            null
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val length = inputBuffer.remaining()
        val output = replaceOutputBuffer(length)
        val processor = dsp
        if (processor == null || !live || length % bytesPerFrame() != 0) {
            output.put(inputBuffer)
        } else {
            read(inputBuffer, length)
            val frames = length / bytesPerFrame()
            processor.process(samples, frames)
            write(output, frames * channelCount)
        }
        output.flip()
    }

    override fun onFlush() {
        dsp?.reset()
    }

    private fun supports(encoding: Int): Boolean =
        encoding == C.ENCODING_PCM_8BIT ||
            encoding == C.ENCODING_PCM_16BIT ||
            encoding == C.ENCODING_PCM_FLOAT

    private fun bytesPerSample(): Int = when (encoding) {
        C.ENCODING_PCM_8BIT -> 1
        C.ENCODING_PCM_16BIT -> 2
        else -> 4
    }

    private fun bytesPerFrame(): Int = bytesPerSample() * channelCount

    /** Converts interleaved PCM into [samples] and consumes the input buffer. */
    private fun read(buffer: ByteBuffer, length: Int) {
        val source = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val count = length / bytesPerSample()
        if (samples.size < count) samples = FloatArray(count)
        when (encoding) {
            C.ENCODING_PCM_8BIT -> for (i in 0 until count) {
                // 8-bit PCM is unsigned, centred at 128.
                samples[i] = ((source.get().toInt() and 0xFF) - 128) / 128f
            }
            C.ENCODING_PCM_16BIT -> for (i in 0 until count) {
                samples[i] = source.getShort() / 32768f
            }
            else -> for (i in 0 until count) {
                samples[i] = source.getFloat()
            }
        }
        buffer.position(buffer.limit())
    }

    /** Converts [samples] back into the output buffer, clamped to the format. */
    private fun write(buffer: ByteBuffer, count: Int) {
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        when (encoding) {
            C.ENCODING_PCM_8BIT -> for (i in 0 until count) {
                buffer.put((samples[i] * 128f + 128f).roundToInt().coerceIn(0, 255).toByte())
            }
            C.ENCODING_PCM_16BIT -> for (i in 0 until count) {
                // 32768 is the negative full scale, so positive peaks stop one
                // step short instead of wrapping to the opposite sign.
                buffer.putShort((samples[i] * 32768f).roundToInt().coerceIn(-32768, 32767).toShort())
            }
            else -> for (i in 0 until count) {
                buffer.putFloat(samples[i])
            }
        }
    }
}
