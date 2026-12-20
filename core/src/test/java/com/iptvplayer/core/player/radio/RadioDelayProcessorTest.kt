@file:Suppress("DEPRECATION")

package com.iptvplayer.core.player.radio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The radio delay sits in the PCM path, so the tests feed synthetic buffers
 * through the real [AudioProcessor] contract and compare the bytes: exact
 * delay in frames, nothing lost or reordered when the delay changes, a
 * bounded buffer and a flush that really clears it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RadioDelayProcessorTest {

    private val mono16 = AudioProcessor.AudioFormat(48_000, 1, C.ENCODING_PCM_16BIT)
    private val stereo16 = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)

    /** A sample that is never zero, so inserted silence is easy to tell apart. */
    private fun sample(index: Int): Short = ((index % 30_000) + 1).toShort()

    private fun pcm16(values: ShortArray): ByteArray =
        ByteBuffer.allocate(values.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            .apply { values.forEach { putShort(it) } }
            .array()

    private fun shorts(bytes: ByteArray): ShortArray {
        val source = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return ShortArray(source.remaining()).also { source.get(it) }
    }

    private fun RadioDelayProcessor.ready(format: AudioProcessor.AudioFormat) {
        configure(format)
        flush()
    }

    private fun RadioDelayProcessor.outputBytes(): ByteArray {
        val output = getOutput()
        return ByteArray(output.remaining()).also { output.get(it) }
    }

    /** Feeds [input] in frame-aligned chunks and collects everything the processor emits. */
    private fun RadioDelayProcessor.feed(
        input: ByteArray,
        frameSize: Int,
        chunkFrames: Int = 443,
    ): ByteArray {
        val collected = ByteArrayOutputStream()
        var offset = 0
        val chunkBytes = chunkFrames * frameSize
        while (offset < input.size) {
            val end = minOf(offset + chunkBytes, input.size)
            queueInput(ByteBuffer.wrap(input.copyOfRange(offset, end)))
            collected.write(outputBytes())
            offset = end
        }
        return collected.toByteArray()
    }

    @Test
    fun `pcm comes out exactly delay frames later`() {
        val processor = RadioDelayProcessor()
        processor.ready(mono16)
        processor.setDelayMs(1_000)
        val input = ShortArray(60_000) { sample(it) }

        val output = shorts(processor.feed(pcm16(input), frameSize = 2))

        assertEquals(60_000, output.size)
        assertTrue(
            "a delay must start with silence",
            output.copyOfRange(0, 48_000).all { it.toInt() == 0 },
        )
        assertArrayEquals(input.copyOfRange(0, 12_000), output.copyOfRange(48_000, 60_000))

        val rest = ShortArray(48_000) { sample(60_000 + it) }
        val output2 = shorts(processor.feed(pcm16(rest), frameSize = 2))
        assertEquals(48_000, output2.size)
        assertArrayEquals(input.copyOfRange(12_000, 60_000), output2)
    }

    @Test
    fun `stereo frames stay aligned`() {
        val processor = RadioDelayProcessor()
        processor.ready(stereo16)
        processor.setDelayMs(500)
        val input = ShortArray(60_000) { sample(it) }

        val output = shorts(processor.feed(pcm16(input), frameSize = 4, chunkFrames = 337))

        assertEquals(60_000, output.size)
        assertTrue(output.copyOfRange(0, 48_000).all { it.toInt() == 0 })
        assertArrayEquals(input.copyOfRange(0, 12_000), output.copyOfRange(48_000, 60_000))
    }

    @Test
    fun `zero delay passes pcm through`() {
        val processor = RadioDelayProcessor()
        processor.ready(mono16)
        val input = ShortArray(4_000) { sample(it) }

        assertArrayEquals(input, shorts(processor.feed(pcm16(input), frameSize = 2)))
    }

    @Test
    fun `growing the delay inserts exactly the extra frames as silence`() {
        val processor = RadioDelayProcessor()
        processor.ready(mono16)
        processor.setDelayMs(500)
        val first = ShortArray(24_000) { sample(it) }
        val held = shorts(processor.feed(pcm16(first), frameSize = 2))
        assertTrue("filling the first delay must be silent", held.all { it.toInt() == 0 })

        processor.setDelayMs(1_500)
        val second = ShortArray(72_000) { sample(24_000 + it) }
        val output = shorts(processor.feed(pcm16(second), frameSize = 2))

        assertEquals("growing by 1 s must insert 1 s of silence", 48_000, output.count { it.toInt() == 0 })
        assertArrayEquals(first, output.filter { it.toInt() != 0 }.toShortArray())
        assertEquals("the new delay holds 1.5 s", 72_000, processor.bufferedFrames())

        val third = ShortArray(24_000) { sample(96_000 + it) }
        val later = shorts(processor.feed(pcm16(third), frameSize = 2))
        assertArrayEquals(second.copyOfRange(0, 24_000), later)
    }

    @Test
    fun `shrinking the delay preserves every sample exactly once`() {
        val processor = RadioDelayProcessor()
        processor.ready(mono16)
        processor.setDelayMs(1_500)
        val first = ShortArray(72_000) { sample(it) }
        val held = shorts(processor.feed(pcm16(first), frameSize = 2))
        assertTrue(held.all { it.toInt() == 0 })

        processor.setDelayMs(500)
        val second = ShortArray(72_000) { sample(72_000 + it) }
        val output = shorts(processor.feed(pcm16(second), frameSize = 2))

        // No sample is dropped and none is repeated: after the leading silence
        // the stream is the input in order, just played faster while draining.
        assertArrayEquals(first + second.copyOfRange(0, 48_000), output)
        assertEquals("the rest is still buffered, not lost", 24_000, processor.bufferedFrames())
    }

    @Test
    fun `delay changes preserve every input sample exactly once`() {
        val processor = RadioDelayProcessor()
        processor.ready(mono16)
        val input = ShortArray(120_000) { sample(it) }
        val out = ByteArrayOutputStream()

        processor.setDelayMs(500)
        out.write(processor.feed(pcm16(input.copyOfRange(0, 30_000)), frameSize = 2))
        processor.setDelayMs(2_000)
        out.write(processor.feed(pcm16(input.copyOfRange(30_000, 60_000)), frameSize = 2))
        processor.setDelayMs(500)
        out.write(processor.feed(pcm16(input.copyOfRange(60_000, 90_000)), frameSize = 2))
        processor.setDelayMs(1_500)
        out.write(processor.feed(pcm16(input.copyOfRange(90_000, 120_000)), frameSize = 2))
        // Let the backlog drain so every real sample has come out.
        out.write(processor.feed(pcm16(ShortArray(1_500 * 48)), frameSize = 2))

        val actual = shorts(out.toByteArray()).filter { it.toInt() != 0 }.toShortArray()
        assertArrayEquals(input, actual)
    }

    @Test
    fun `the delay buffer is bounded by the configured delay`() {
        val processor = RadioDelayProcessor()
        processor.ready(stereo16)
        processor.setDelayMs(500)
        processor.feed(pcm16(ShortArray(10_000)), frameSize = 4)
        assertEquals(24_000 + 1, processor.bufferCapacity())

        processor.setDelayMs(30_000)
        processor.feed(pcm16(ShortArray(10_000)), frameSize = 4)
        assertEquals(1_440_000 + 1, processor.bufferCapacity())
        assertTrue(processor.bufferCapacity() <= RadioDelayProcessor.MAX_DELAY_MS * 48 + 1)
    }

    @Test
    fun `flush clears the buffer and the old audio`() {
        val processor = RadioDelayProcessor()
        processor.ready(mono16)
        processor.setDelayMs(1_000)
        processor.feed(pcm16(ShortArray(60_000) { sample(it) }), frameSize = 2)
        assertTrue(processor.bufferedFrames() > 0)

        processor.flush()

        assertEquals(0, processor.bufferedFrames())
        assertEquals(0, processor.bufferCapacity())
        val next = ShortArray(1_000) { sample(it) }
        val output = shorts(processor.feed(pcm16(next), frameSize = 2))
        assertTrue("a flushed delay must start silent again", output.all { it.toInt() == 0 })
    }

    @Test
    fun `the delay moves in half-second steps and stops at 30 s`() {
        val processor = RadioDelayProcessor()

        processor.setDelayMs(749)
        assertEquals(500, processor.delayMs())
        processor.setDelayMs(750)
        assertEquals(1_000, processor.delayMs())
        processor.setDelayMs(-1)
        assertEquals(0, processor.delayMs())
        processor.setDelayMs(31_000)
        assertEquals(30_000, processor.delayMs())
    }

    @Test
    fun `a compressed encoding passes through untouched`() {
        val processor = RadioDelayProcessor()
        val ac3 = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_AC3)

        assertEquals(AudioProcessor.AudioFormat.NOT_SET, processor.configure(ac3))
        processor.flush()
        val bytes = ByteArray(256) { (it * 3).toByte() }
        processor.queueInput(ByteBuffer.wrap(bytes.copyOf()))

        val output = processor.outputBytes()
        assertArrayEquals(bytes, output)
    }
}
