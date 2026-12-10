package com.iptvplayer.core.ui.theme

import androidx.compose.ui.graphics.Color
import com.iptvplayer.core.data.prefs.AccentColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccentColorsTest {

    @Test
    fun `every accent has its own colour in both themes`() {
        AccentColor.entries.forEach { accent ->
            val dark = AccentColors.color(accent, dark = true)
            val light = AccentColors.color(accent, dark = false)
            assertNotEquals("$accent dark must differ from its light colour", dark, light)
        }
        val distinct = AccentColor.entries.map { AccentColors.color(it, dark = true) }.toSet()
        assertEquals("two accents share a colour", AccentColor.entries.size, distinct.size)
    }

    @Test
    fun `the text on every accent is readable`() {
        AccentColor.entries.forEach { accent ->
            val background = AccentColors.color(accent, dark = true)
            val on = AccentColors.onColor(background)
            val bgLum = luminance(background)
            val onLum = luminance(on)
            assertTrue("$accent: on-colour must contrast", kotlin.math.abs(bgLum - onLum) > 0.35)
        }
    }

    @Test
    fun `a container sits between the surface and the accent`() {
        val surface = Color(0xFF0A0A0A)
        val accent = AccentColors.color(AccentColor.Azure, dark = true)
        val container = AccentColors.container(surface, accent)
        assertNotEquals(surface, container)
        assertNotEquals(accent, container)
        assertTrue(luminance(container) in luminance(surface)..luminance(accent))
    }

    private fun luminance(color: Color): Float =
        0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue
}
