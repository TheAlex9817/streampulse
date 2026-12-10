package com.iptvplayer.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TmdbQueryTest {

    @Test
    fun `provider decoration is stripped from the title`() {
        assertEquals("La vorágine", TmdbQuery.clean("|ES| La vorágine (2025)"))
        assertEquals("Payback", TmdbQuery.clean("Payback (2023)"))
        assertEquals("The Last of Us", TmdbQuery.clean("[US] The Last of Us FHD"))
        assertEquals("WondLa", TmdbQuery.clean("WondLa HEVC 4K"))
    }

    @Test
    fun `words that belong to the title survive`() {
        assertEquals("Will Trent Agente Especial", TmdbQuery.clean("Will Trent Agente Especial (2023)"))
        assertEquals("Under the Bridge", TmdbQuery.clean("Under the Bridge"))
    }

    @Test
    fun `the year is read when the provider includes it`() {
        assertEquals(2023, TmdbQuery.year("Payback (2023)"))
        assertEquals(2025, TmdbQuery.year("La vorágine [2025]"))
        assertNull(TmdbQuery.year("La vorágine"))
    }

    @Test
    fun `the exact title beats a longer one and results without poster are ignored`() {
        val candidates = listOf(
            TmdbCandidate("Payback 2", 2023, "/long.jpg"),
            TmdbCandidate("Payback", 2023, "/exact.jpg"),
            TmdbCandidate("Payback", 2023, null),
        )
        assertEquals("/exact.jpg", TmdbQuery.bestPoster(candidates, "Payback", 2023))
    }

    @Test
    fun `nothing is chosen when no title matches`() {
        val candidates = listOf(TmdbCandidate("Another Show", 2020, "/other.jpg"))
        assertNull(TmdbQuery.bestPoster(candidates, "Payback", 2023))
    }

    @Test
    fun `poster paths become full TMDB urls`() {
        assertEquals("https://image.tmdb.org/t/p/w500/abc.jpg", TmdbQuery.posterUrl("/abc.jpg"))
        assertEquals("https://image.tmdb.org/t/p/w500/abc.jpg", TmdbQuery.posterUrl("abc.jpg"))
    }
}
