package com.iptvplayer.core.common

import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The live audio stages are optional DSP, so the tests pin the promises the
 * settings make: off is exact passthrough, on stays bounded and never clips,
 * and a level change moves the gain smoothly instead of stepping it.
 */
class LiveAudioTest {

    private val bothOn = LiveAudioOptions(volumeLeveling = true, dialogueEnhancement = true)

    private fun process(
        options: LiveAudioOptions,
        input: FloatArray,
        frames: Int = input.size / 2,
        channels: Int = 2,
    ): FloatArray {
        val dsp = LiveAudioDsp(options, 48_000, channels)
        val output = input.copyOf()
        dsp.process(output, frames)
        return output
    }

    @Test
    fun `both stages off leave the samples untouched`() {
        val input = floatArrayOf(0.1f, -0.2f, 0.3f, -0.4f, 0.5f, -0.6f)

        val output = process(LiveAudioOptions(), input, frames = 3)

        assertArrayEquals(input, output, 0f)
    }

    @Test
    fun `quiet audio is raised but the gain stays bounded`() {
        val frames = 48_000 * 5
        val input = FloatArray(frames * 2) { 0.02f }

        val output = process(LiveAudioOptions(volumeLeveling = true), input, frames)

        val settled = output.copyOfRange(output.size - 4_800, output.size).maxOf { abs(it) }
        assertTrue("quiet audio was not raised: $settled", settled > 0.03f)
        assertTrue("gain exceeded its bound: $settled", settled <= 0.02f * 4f + 0.001f)
    }

    @Test
    fun `loud audio is attenuated toward the target`() {
        val frames = 48_000
        val input = FloatArray(frames * 2) { 0.5f }

        val output = process(LiveAudioOptions(volumeLeveling = true), input, frames)

        val settled = abs(output.last())
        assertTrue("loud audio was not attenuated: $settled", settled < 0.2f)
    }

    @Test
    fun `a sudden level change moves the gain smoothly`() {
        val dsp = LiveAudioDsp(LiveAudioOptions(volumeLeveling = true), 48_000, 2)
        val quiet = FloatArray(48_000 * 2 * 2) { 0.02f }
        dsp.process(quiet, 48_000 * 2)
        val loud = FloatArray(100 * 2) { 0.2f }

        dsp.process(loud, 100)

        for (i in 2 until loud.size) {
            val step = abs(loud[i] - loud[i - 1])
            assertTrue("gain stepped by $step", step < 0.001f)
        }
    }

    @Test
    fun `the output never clips`() {
        val frames = 48_000
        val input = FloatArray(frames * 2) { if (it % 2 == 0) 1f else -1f }

        val output = process(bothOn, input, frames)

        output.forEach { assertTrue("clipped sample: $it", abs(it) <= 1f) }
    }

    @Test
    fun `reset starts the gain over`() {
        val dsp = LiveAudioDsp(LiveAudioOptions(volumeLeveling = true), 48_000, 1)
        dsp.process(FloatArray(48_000) { 0.5f }, 48_000)

        dsp.reset()
        val probe = FloatArray(8) { 0.01f }
        dsp.process(probe, probe.size)

        assertEquals(0.01f, probe[0], 0.001f)
    }

    @Test
    fun `dialogue enhancement lifts a centred voice and tames the sides`() {
        val frames = 4_800
        val centred = FloatArray(frames * 2) { 0.2f }
        val sides = FloatArray(frames * 2) { if (it % 2 == 0) 0.2f else -0.2f }

        val centredOut = process(LiveAudioOptions(dialogueEnhancement = true), centred, frames)
        val sidesOut = process(LiveAudioOptions(dialogueEnhancement = true), sides, frames)

        assertTrue("centre was not lifted: ${centredOut.last()}", abs(centredOut.last()) > 0.2f)
        assertTrue("sides were not tamed: ${sidesOut.last()}", abs(sidesOut.last()) < 0.2f)
    }

    @Test
    fun `a mono stream is enhanced without a mid side stage`() {
        val frames = 4_800
        val input = FloatArray(frames) { 0.2f }

        val output = process(LiveAudioOptions(dialogueEnhancement = true), input, frames, channels = 1)

        // No stereo image to tilt: only the presence filter, which is flat at DC.
        assertEquals(0.2f, output.last(), 0.01f)
    }
}
