package com.iptvplayer.core.player

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackChoiceTest {

    @Test
    fun `a distinct label is shown with its language`() {
        assertEquals("Español (es)", TrackChoice("es", "Español").display)
    }

    @Test
    fun `a label equal to the language is not repeated`() {
        assertEquals("es", TrackChoice("es", "es").display)
        assertEquals("es", TrackChoice("es", "ES").display)
    }

    @Test
    fun `a blank label falls back to the language`() {
        assertEquals("en", TrackChoice("en", "").display)
    }
}
