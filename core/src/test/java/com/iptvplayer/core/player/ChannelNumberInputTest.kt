package com.iptvplayer.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChannelNumberInputTest {

    @Test
    fun `digits accumulate`() {
        var text = ""
        listOf(1, 2, 3).forEach { text = ChannelNumberInput.append(text, it) }
        assertEquals("123", text)
    }

    @Test
    fun `only the last four digits are kept`() {
        var text = ""
        listOf(1, 2, 3, 4, 5).forEach { text = ChannelNumberInput.append(text, it) }
        assertEquals("2345", text)
    }

    @Test
    fun `a number resolves to its value`() {
        assertEquals(12, ChannelNumberInput.resolve("12"))
        assertEquals(120, ChannelNumberInput.resolve("0120"))
    }

    @Test
    fun `an empty or zero entry resolves to nothing`() {
        assertNull(ChannelNumberInput.resolve(""))
        assertNull(ChannelNumberInput.resolve("0"))
        assertNull(ChannelNumberInput.resolve("x"))
    }
}
