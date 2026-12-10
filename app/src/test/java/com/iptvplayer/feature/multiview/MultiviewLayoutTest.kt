package com.iptvplayer.feature.multiview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Invariants of the mosaic presets: the layout picker and the persisted id
 * assume them, and a bad cell would leave a hole or paint outside the screen.
 */
class MultiviewLayoutTest {

    @Test
    fun `ids are unique and round-trip`() {
        val ids = MultiviewLayout.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        MultiviewLayout.entries.forEach { layout ->
            assertEquals(layout, MultiviewLayout.fromId(layout.id))
        }
    }

    @Test
    fun `an unknown id falls back to the default`() {
        assertEquals(MultiviewLayout.Grid2x2, MultiviewLayout.fromId("nope"))
        assertEquals(MultiviewLayout.Grid2x2, MultiviewLayout.fromId(null))
    }

    @Test
    fun `cells stay on screen and cover it`() {
        MultiviewLayout.entries.forEach { layout ->
            var area = 0.0
            layout.cells.forEach { cell ->
                assertTrue("$layout: negative origin", cell.x >= 0f && cell.y >= 0f)
                assertTrue("$layout: empty cell", cell.width > 0f && cell.height > 0f)
                assertTrue("$layout: off screen", cell.x + cell.width <= 1.001f && cell.y + cell.height <= 1.001f)
                area += cell.width.toDouble() * cell.height
            }
            assertEquals("$layout: uncovered area", 1.0, area, 0.02)
        }
    }

    @Test
    fun `heavy layouts are the ones past nine tiles`() {
        MultiviewLayout.entries.forEach { layout ->
            assertEquals(layout.tileCount > 9, layout.heavy)
        }
        assertTrue(MultiviewLayout.Grid4x3.heavy)
    }
}
