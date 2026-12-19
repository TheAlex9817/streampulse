package com.iptvplayer.core.player

import com.iptvplayer.core.data.prefs.ImagePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoEffectsTest {

    private val width = 1920
    private val height = 1080

    @Test
    fun `standard without sharpening has no pass`() {
        assertTrue(videoEffects(ImagePreset.Standard, sharpening = false, width, height).isEmpty())
    }

    @Test
    fun `sharpening keeps the upscale and the convolution`() {
        val effects = videoEffects(ImagePreset.Standard, sharpening = true, width, height)
        assertEquals(2, effects.size)
        assertTrue(effects[1] is SharpenConvolution)
    }

    @Test
    fun `every preset is exactly one colour pass`() {
        for (preset in ImagePreset.entries) {
            val effects = videoEffects(preset, sharpening = false, width, height)
            val expected = if (preset == ImagePreset.Standard) 0 else 1
            assertEquals("$preset passes", expected, effects.count { it is ImagePresetLut })
            assertEquals("$preset total", expected, effects.size)
        }
    }

    @Test
    fun `a preset adds one pass after the sharpening`() {
        val effects = videoEffects(ImagePreset.Sports, sharpening = true, width, height)
        assertEquals(3, effects.size)
        assertTrue(effects[1] is SharpenConvolution)
        assertTrue(effects[2] is ImagePresetLut)
    }

    @Test
    fun `standard has no colour cube`() {
        assertNull(ImagePreset.Standard.lutCube())
    }

    @Test
    fun `preset cubes are opaque, bounded and distinct`() {
        val cubes = ImagePreset.entries.mapNotNull { it.lutCube() }
        assertEquals(ImagePreset.entries.size - 1, cubes.size)
        for (cube in cubes) {
            assertEquals(17, cube.size)
            assertEquals(17, cube[0].size)
            assertEquals(17, cube[0][0].size)
            for (plane in cube) for (row in plane) for (pixel in row) {
                assertEquals(0xFF, (pixel ushr 24) and 0xFF)
                assertEquals(pixel, pixel and 0xFFFFFF or (0xFF shl 24))
            }
        }
        val flat = cubes.map { cube ->
            cube.flatMap { plane -> plane.flatMap { row -> row.asIterable() } }
        }
        assertEquals("each preset must grade differently", flat.size, flat.toSet().size)
    }

    @Test
    fun `a neutral grey keeps the three channels equal`() {
        for (preset in ImagePreset.entries) {
            val cube = preset.lutCube() ?: continue
            for (step in 0..cube.lastIndex) {
                val pixel = cube[step][step][step]
                val red = (pixel shr 16) and 0xFF
                val green = (pixel shr 8) and 0xFF
                val blue = pixel and 0xFF
                assertEquals("$preset red/green at $step", red, green)
                assertEquals("$preset green/blue at $step", green, blue)
            }
        }
    }

    @Test
    fun `the dominant colour keeps its channel`() {
        for (preset in ImagePreset.entries) {
            val cube = preset.lutCube() ?: continue
            val last = cube.lastIndex
            fun channels(pixel: Int) =
                listOf((pixel shr 16) and 0xFF, (pixel shr 8) and 0xFF, pixel and 0xFF)
            // A red-dominant input must still be red-dominant, and likewise
            // for blue: a swapped channel order would fail these.
            val red = channels(cube[last][0][0])
            assertTrue("$preset red passes green", red[0] >= red[1])
            assertTrue("$preset red passes blue", red[0] >= red[2])
            val blue = channels(cube[0][0][last])
            assertTrue("$preset blue passes red", blue[2] >= blue[0])
            assertTrue("$preset blue passes green", blue[2] >= blue[1])
        }
    }

    @Test
    fun `sports spreads colour more than soft`() {
        fun spread(preset: ImagePreset): Int {
            val cube = preset.lutCube()!!
            val pixel = cube[cube.lastIndex][0][0]
            val channels = listOf((pixel shr 16) and 0xFF, (pixel shr 8) and 0xFF, pixel and 0xFF)
            return channels.max() - channels.min()
        }
        assertTrue(spread(ImagePreset.Sports) > spread(ImagePreset.Soft))
    }

    @Test
    fun `black and white stay at the ends of the cube`() {
        val cube = ImagePreset.Vivid.lutCube()!!
        val last = cube.lastIndex
        assertEquals(0xFF000000.toInt(), cube[0][0][0])
        assertEquals(0xFFFFFFFF.toInt(), cube[last][last][last])
    }
}
