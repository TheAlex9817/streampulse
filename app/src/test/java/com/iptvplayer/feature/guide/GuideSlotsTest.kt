package com.iptvplayer.feature.guide

import com.iptvplayer.core.data.model.EpgProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The time-axis cells of one guide row.
 *
 * Every assertion is on the observable output of [guideSlots]: the grid lays a
 * cell out with `endUtc - startUtc`, so a negative width is a crash, and a cell
 * outside the window would desync the row from the shared time axis.
 */
class GuideSlotsTest {

    private val hour = 3_600_000L

    private fun program(start: Long, end: Long, title: String = "p") = EpgProgram(
        playlistId = 1,
        xmltvChannelId = "ch",
        title = title,
        startUtc = start,
        endUtc = end,
    )

    @Test
    fun `a gap before the first programme keeps its width`() {
        val first = program(2 * hour, 3 * hour)

        val slots = guideSlots(listOf(first), windowStart = 0L, windowEnd = 4 * hour)

        assertEquals(
            listOf(
                GuideSlot(null, 0L, 2 * hour),
                GuideSlot(first, 2 * hour, 3 * hour),
                GuideSlot(null, 3 * hour, 4 * hour),
            ),
            slots,
        )
    }

    @Test
    fun `contiguous programmes leave no gap between them`() {
        val a = program(1 * hour, 2 * hour)
        val b = program(2 * hour, 3 * hour)

        val slots = guideSlots(listOf(b, a), windowStart = 1 * hour, windowEnd = 3 * hour)

        assertEquals(
            listOf(
                GuideSlot(a, 1 * hour, 2 * hour),
                GuideSlot(b, 2 * hour, 3 * hour),
            ),
            slots,
        )
    }

    @Test
    fun `overlapping programmes never overlap their cells`() {
        val a = program(1 * hour, 3 * hour)
        val b = program(2 * hour, 4 * hour)

        val slots = guideSlots(listOf(a, b), windowStart = 0L, windowEnd = 5 * hour)

        slots.zipWithNext().forEach { (left, right) -> assertTrue(left.endUtc <= right.startUtc) }
        assertEquals(5 * hour, slots.last().endUtc)
    }

    @Test
    fun `programmes straddling the window are clipped to it`() {
        val straddling = program(-1 * hour, 2 * hour)

        val slots = guideSlots(listOf(straddling), windowStart = 0L, windowEnd = 4 * hour)

        assertEquals(
            listOf(
                GuideSlot(straddling, 0L, 2 * hour),
                GuideSlot(null, 2 * hour, 4 * hour),
            ),
            slots,
        )
    }

    @Test
    fun `a programme that ends before it starts is dropped`() {
        // RED: the old builder emitted a cell from 2h to 1h (negative width).
        val slots = guideSlots(listOf(program(2 * hour, 1 * hour)), windowStart = 0L, windowEnd = 4 * hour)

        assertEquals(listOf(GuideSlot(null, 0L, 4 * hour)), slots)
    }

    @Test
    fun `a zero-length programme is dropped`() {
        val slots = guideSlots(listOf(program(2 * hour, 2 * hour)), windowStart = 0L, windowEnd = 4 * hour)

        assertEquals(listOf(GuideSlot(null, 0L, 4 * hour)), slots)
    }

    @Test
    fun `a programme outside the window is ignored`() {
        // The DAO filters these, but the builder must not emit a gap past the window.
        val slots = guideSlots(listOf(program(5 * hour, 6 * hour)), windowStart = 0L, windowEnd = 4 * hour)

        assertEquals(listOf(GuideSlot(null, 0L, 4 * hour)), slots)
    }

    @Test
    fun `every cell is ordered, positive and inside the window whatever the input`() {
        val programs = listOf(
            program(3 * hour, 1 * hour),
            program(0L, 0L),
            program(-2 * hour, 9 * hour),
            program(2 * hour, 5 * hour),
            program(10 * hour, 11 * hour),
        )

        val slots = guideSlots(programs, windowStart = 0L, windowEnd = 6 * hour)

        slots.forEach { slot ->
            assertTrue("${slot.startUtc}..${slot.endUtc}", slot.endUtc > slot.startUtc)
            assertTrue(slot.startUtc >= 0L)
            assertTrue(slot.endUtc <= 6 * hour)
        }
        slots.zipWithNext().forEach { (left, right) -> assertEquals(left.endUtc, right.startUtc) }
        assertEquals(0L, slots.first().startUtc)
        assertEquals(6 * hour, slots.last().endUtc)
    }
}
