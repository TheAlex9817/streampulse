package com.iptvplayer.feature.multiview

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Regression pin for the focused tile: shrinking a mosaic whose remaining tiles
 * are all empty used to leave the old index behind, so the next put() indexed
 * out of bounds.
 */
class MultiviewActiveIndexTest {

    @Test
    fun `keeps the active tile when it survived a resize`() {
        assertEquals(2, resolveActiveIndex(listOf(true, false, true), current = 2))
    }

    @Test
    fun `falls back to the first occupied tile`() {
        assertEquals(1, resolveActiveIndex(listOf(false, true, false), current = 8))
    }

    @Test
    fun `returns no tile when the mosaic is empty`() {
        assertEquals(-1, resolveActiveIndex(List(9) { false }, current = 8))
    }
}
