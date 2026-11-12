package com.iptvplayer.core.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class GeneratedLogoTest {

    @Test
    fun `ignores the country prefix and quality suffixes`() {
        assertEquals("ML", initialsOf("|ES| M+ LALIGA TV FHD (HEVC)"))
    }

    @Test
    fun `uses the first two meaningful words`() {
        assertEquals("DL", initialsOf("DAZN LALIGA FHD"))
    }

    @Test
    fun `ignores a trailing year`() {
        assertEquals("P", initialsOf("Payback (2023)"))
    }

    @Test
    fun `colour is stable for the same name`() {
        assertEquals(colorFor("M+ LALIGA"), colorFor("M+ LALIGA"))
    }
}
