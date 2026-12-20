@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package com.iptvplayer.core.player.radio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Bounded, adjustable PCM delay for the radio-sync path.
 *
 * The delay is a byte ring of whole PCM frames, so channels never get mixed:
 * a frame written together is read together. [setDelayMs] may change the delay
 * while audio is flowing, and no sample is dropped, repeated or cut:
 *
 * - **Growing the delay** keeps writing the input into the ring and emits one
 *   frame of silence per input frame until the ring holds the new delay. The
 *   station is silent for exactly the difference and then resumes, sample for
 *   sample, where it left off.
 * - **Shrinking the delay** emits the buffered audio twice as fast as the input
 *   (two frames out per frame in) until the ring holds the new delay. Every
 *   buffered sample is still played exactly once; the cost is a brief pitch-up,
 *   never a click, a gap or a repeated frame.
 *
 * Memory is the ring for the largest delay configured since the last flush
 * times the frame size: at most 30 s x sample rate x frame size, released by
 * the flush a stop or a seek performs. It never grows with playback time.
 *
 * Only linear PCM is delayed: inserting silence into a compressed
 * (passthrough) bitstream would corrupt it, so those encodings are bypassed.
 */
@OptIn(UnstableApi::class)
class RadioDelayProcessor : BaseAudioProcessor() {

    /**
     * The requested delay. Written from the app thread, read once per audio
     * callback, so a change lands on the next buffer and never tears one.
     */
    @Volatile
    private var targetMs = 0

    private var sampleRate = 0
    private var frameSize = 0
    private var ring: ByteArray = EMPTY
    private var capacityFrames = 0
    private var readPos = 0
    private var writePos = 0
    private var queuedFrames = 0
    private var silence = EMPTY

    /** Sets the delay, quantized to [DELAY_STEP_MS] steps and clamped to [MAX_DELAY_MS]. */
    fun setDelayMs(ms: Int) {
        val clamped = ms.coerceIn(0, MAX_DELAY_MS)
        targetMs = (clamped + DELAY_STEP_MS / 2) / DELAY_STEP_MS * DELAY_STEP_MS
    }

    /** The quantized delay that is in effect, in milliseconds. */
    fun delayMs(): Int = targetMs

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        sampleRate = inputAudioFormat.sampleRate
        frameSize = if (isLinearPcm(inputAudioFormat.encoding)) inputAudioFormat.bytesPerFrame else 0
        silence = if (frameSize > 0) ByteArray(frameSize) else EMPTY
        clear()
        return if (frameSize > 0 && sampleRate > 0) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val frame = frameSize
        val length = inputBuffer.remaining()
        if (frame == 0 || length % frame != 0) {
            val output = replaceOutputBuffer(length)
            output.put(inputBuffer)
            output.flip()
            return
        }
        val frames = length / frame
        val target = targetFrames()
        ensureCapacity(target + 1)
        // Size the output first: the buffer is then written exactly once with
        // nothing left over, and no byte of a reused buffer leaks into the gap.
        var backlog = queuedFrames
        var outFrames = 0
        repeat(frames) {
            backlog++
            outFrames++
            if (backlog > target) {
                backlog--
                if (backlog > target) {
                    outFrames++
                    backlog--
                }
            }
        }
        val output = replaceOutputBuffer(outFrames * frame)
        val line = ring
        repeat(frames) {
            inputBuffer.get(line, writePos * frame, frame)
            writePos = advance(writePos)
            queuedFrames++
            if (queuedFrames <= target) {
                output.put(silence, 0, frame)
            } else {
                output.put(line, readPos * frame, frame)
                readPos = advance(readPos)
                queuedFrames--
                if (queuedFrames > target) {
                    output.put(line, readPos * frame, frame)
                    readPos = advance(readPos)
                    queuedFrames--
                }
            }
        }
        output.flip()
    }

    override fun onFlush() {
        clear()
    }

    override fun onReset() {
        clear()
    }

    /** Frames the ring can hold: the largest delay requested since the last flush, plus one. */
    internal fun bufferCapacity(): Int = capacityFrames

    /** Frames currently waiting in the ring. */
    internal fun bufferedFrames(): Int = queuedFrames

    private fun targetFrames(): Int = (targetMs.toLong() * sampleRate / 1000L).toInt()

    private fun clear() {
        ring = EMPTY
        capacityFrames = 0
        readPos = 0
        writePos = 0
        queuedFrames = 0
    }

    private fun advance(position: Int): Int = if (position + 1 == capacityFrames) 0 else position + 1

    /**
     * Grows the ring to [frames] when the delay asked for more than the current
     * one, copying the pending audio in playback order. It only ever grows, so
     * no allocation happens while the delay is stable.
     */
    private fun ensureCapacity(frames: Int) {
        if (frames <= capacityFrames) return
        val frame = frameSize
        val grown = ByteArray(frames * frame)
        if (queuedFrames > 0) {
            var read = readPos
            var write = 0
            repeat(queuedFrames) {
                System.arraycopy(ring, read * frame, grown, write * frame, frame)
                read = advance(read)
                write++
            }
        }
        ring = grown
        capacityFrames = frames
        readPos = 0
        writePos = queuedFrames
    }

    private fun isLinearPcm(encoding: Int): Boolean = when (encoding) {
        C.ENCODING_PCM_8BIT,
        C.ENCODING_PCM_16BIT,
        C.ENCODING_PCM_24BIT,
        C.ENCODING_PCM_32BIT,
        C.ENCODING_PCM_FLOAT,
        -> true

        else -> false
    }

    companion object {
        /** Longest delay the engine accepts: 30 s. */
        const val MAX_DELAY_MS = 30_000

        /** The delay moves in half-second steps. */
        const val DELAY_STEP_MS = 500

        private val EMPTY = ByteArray(0)
    }
}
