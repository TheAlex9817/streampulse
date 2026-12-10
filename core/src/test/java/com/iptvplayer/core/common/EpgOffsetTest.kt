package com.iptvplayer.core.common

import com.iptvplayer.core.data.model.EpgProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class EpgOffsetTest {

    private val program = EpgProgram(
        id = 7,
        playlistId = 1,
        xmltvChannelId = "one.news",
        title = "Show",
        startUtc = 1_000_000L,
        endUtc = 1_600_000L,
    )

    @Test
    fun `an offset moves both ends and keeps identity`() {
        val shifted = EpgOffset.shift(program, 60)
        assertEquals(7L, shifted.id)
        assertEquals("Show", shifted.title)
        assertEquals(1_000_000L + 60 * 60_000L, shifted.startUtc)
        assertEquals(1_600_000L + 60 * 60_000L, shifted.endUtc)
    }

    @Test
    fun `zero offset returns the same instance`() {
        assertSame(program, EpgOffset.shift(program, 0))
    }

    @Test
    fun `a negative offset moves backwards`() {
        assertEquals(1_000_000L - 30 * 60_000L, EpgOffset.shift(program, -30).startUtc)
    }

    @Test
    fun `providerNow is the inverse of the shift`() {
        val now = 2_000_000L
        assertEquals(now - 60 * 60_000L, EpgOffset.providerNow(now, 60))
    }
}
