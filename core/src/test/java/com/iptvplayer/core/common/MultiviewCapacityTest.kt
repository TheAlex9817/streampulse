package com.iptvplayer.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MultiviewCapacityTest {

    @Test
    fun `a silent provider has no say`() {
        assertNull(MultiviewCapacity.providerLimit(listOf(null, null)))
        assertNull(MultiviewCapacity.providerLimit(emptyList()))
        assertEquals(12, MultiviewCapacity.panes(12, null))
    }

    @Test
    fun `declared connections from several lines add up`() {
        assertEquals(4, MultiviewCapacity.providerLimit(listOf(2, 2)))
        assertEquals(2, MultiviewCapacity.providerLimit(listOf(2, null, 0)))
    }

    @Test
    fun `the tighter ceiling wins`() {
        assertEquals(2, MultiviewCapacity.panes(heapPanes = 6, providerPanes = 2))
        assertEquals(4, MultiviewCapacity.panes(heapPanes = 4, providerPanes = 12))
    }
}
