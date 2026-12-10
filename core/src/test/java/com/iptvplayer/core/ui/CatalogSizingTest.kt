package com.iptvplayer.core.ui

import com.iptvplayer.core.ui.catalog.heroHeightOf
import com.iptvplayer.core.ui.catalog.posterCellWidthOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure sizing rules of the catalogue grid: a card is artwork plus a title and one
 * line of facts, and the cell has to be narrow enough for the whole card to fit
 * under the header stack (hero + filter row) of each window width class.
 */
class CatalogSizingTest {

    @Test
    fun `cell width is responsive per window class`() {
        assertEquals(108f, posterCellWidthOf(WindowWidth.Compact).value)
        assertEquals(132f, posterCellWidthOf(WindowWidth.Medium).value)
        assertEquals(116f, posterCellWidthOf(WindowWidth.Expanded).value)
    }

    @Test
    fun `hero is a wide banner on a television and a compact block elsewhere`() {
        assertEquals(148f, heroHeightOf(WindowWidth.Expanded).value)
        assertEquals(190f, heroHeightOf(WindowWidth.Compact).value)
        assertEquals(190f, heroHeightOf(WindowWidth.Medium).value)
    }

    /**
     * The design's own canvas is taller than a television: at 540 dp the hero has
     * to leave room for one whole poster, or the first row is cut by the fold and
     * the grid looks broken before the viewer scrolls.
     */
    @Test
    fun `an expanded card fits under the header of a 540 dp television`() {
        val screen = 540f
        val verticalOverscan = 48f
        val filterRow = 56f
        val spacing = 12f
        val available = screen - verticalOverscan -
            heroHeightOf(WindowWidth.Expanded).value - filterRow - spacing
        val cell = posterCellWidthOf(WindowWidth.Expanded).value
        // Artwork at 2:3 plus the title, the facts line and the card padding.
        val card = cell * 1.5f + 76f
        assertTrue("card ${card}dp must fit in ${available}dp", card <= available)
    }
}
