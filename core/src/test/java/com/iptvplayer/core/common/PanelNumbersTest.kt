package com.iptvplayer.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The three shapes a panel uses for the same number. */
class PanelNumbersTest {

    @Test
    fun `an integer, a string and a decimal string are the same id`() {
        assertEquals(42, panelInt("42"))
        assertEquals(42, panelInt("42.0"))
        assertEquals(42, panelInt(" 42 "))
    }

    @Test
    fun `a large id survives as a long`() {
        assertEquals(1_700_000_000L, panelLong("1700000000.0"))
    }

    @Test
    fun `rubbish and absence are null, never a zero`() {
        assertNull(panelInt("abc"))
        assertNull(panelInt(""))
        assertNull(panelInt(null))
    }
}
