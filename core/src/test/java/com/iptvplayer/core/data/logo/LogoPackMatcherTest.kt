package com.iptvplayer.core.data.logo

import org.junit.Assert.assertEquals
import org.junit.Test

class LogoPackMatcherTest {

    @Test
    fun `case, punctuation and quality suffixes do not prevent a match`() {
        assertEquals("bbc one", LogoPackMatcher.normalise("BBC One HD"))
        assertEquals("bbc one", LogoPackMatcher.normalise("bbc_one"))
        assertEquals("bbc one", LogoPackMatcher.normalise("BBC One FHD"))
    }

    @Test
    fun `a country prefix and a bracketed tag are dropped`() {
        assertEquals("la 1", LogoPackMatcher.normalise("ES: La 1"))
        assertEquals("la 1", LogoPackMatcher.normalise("[ES] La 1"))
    }

    @Test
    fun `channels are matched to their logo file`() {
        val logos = listOf("BBC One", "La 1", "Movistar Plus")
        val channels = listOf(
            1L to "BBC One HD",
            2L to "La 1",
            3L to "Unknown Channel",
        )

        val matched = LogoPackMatcher.match(logos, channels)

        assertEquals(mapOf(1L to "BBC One", 2L to "La 1"), matched)
    }

    @Test
    fun `duplicate logos resolve deterministically`() {
        val matched = LogoPackMatcher.match(listOf("BBC One", "bbc one"), listOf(1L to "BBC One"))
        assertEquals("BBC One", matched[1L])
    }
}
