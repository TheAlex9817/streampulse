package com.iptvplayer.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceMemoryBudgetTest {

    @Test
    fun `a low ram box keeps four panes`() {
        assertEquals(4, DeviceMemoryBudget.maxPanes(memoryClassMb = 512, isLowRam = true))
    }

    @Test
    fun `a small heap keeps four panes even when not flagged low ram`() {
        assertEquals(4, DeviceMemoryBudget.maxPanes(memoryClassMb = 128, isLowRam = false))
    }

    @Test
    fun `a mid heap keeps six`() {
        assertEquals(6, DeviceMemoryBudget.maxPanes(memoryClassMb = 192, isLowRam = false))
        assertEquals(6, DeviceMemoryBudget.maxPanes(memoryClassMb = 256, isLowRam = false))
    }

    @Test
    fun `a large heap allows the full mosaic`() {
        assertEquals(12, DeviceMemoryBudget.maxPanes(memoryClassMb = 512, isLowRam = false))
    }

    @Test
    fun `fits compares against the budget`() {
        assertTrue(DeviceMemoryBudget.fits(4, memoryClassMb = 192, isLowRam = false))
        assertFalse(DeviceMemoryBudget.fits(12, memoryClassMb = 192, isLowRam = false))
    }
}
