package com.iptvplayer.core.ui

import com.iptvplayer.core.ui.catalog.heroHeightOf
import com.iptvplayer.core.ui.catalog.posterCellWidthOf
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pure sizing rules of the catalogue grid: a card is artwork plus a two-line
 * title, and the cell has to be narrow enough for both to fit inside the
 * header stack (hero + filter row) on each window width class.
 */
class CatalogSizingTest {

    @Test
    fun `cell width is responsive per window class`() {
        assertEquals(108f, posterCellWidthOf(WindowWidth.Compact).value)
        assertEquals(132f, posterCellWidthOf(WindowWidth.Medium).value)
        assertEquals(128f, posterCellWidthOf(WindowWidth.Expanded).value)
    }

    @Test
    fun `hero is a wide banner on a television and a compact block elsewhere`() {
        assertEquals(150f, heroHeightOf(WindowWidth.Expanded).value)
        assertEquals(180f, heroHeightOf(WindowWidth.Compact).value)
        assertEquals(180f, heroHeightOf(WindowWidth.Medium).value)
    }
}
