package com.iptvplayer.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class EpgSourcesTest {

    @Test
    fun `splits on commas and newlines, trimming and deduplicating`() {
        assertEquals(
            listOf("http://a/epg.xml", "http://b/epg.xml.gz"),
            EpgSources.parse("http://a/epg.xml, http://b/epg.xml.gz\nhttp://a/epg.xml\n"),
        )
    }

    @Test
    fun `blank input has no sources`() {
        assertEquals(emptyList<String>(), EpgSources.parse("  \n , "))
        assertEquals(emptyList<String>(), EpgSources.parse(null))
    }

    @Test
    fun `join round-trips through parse`() {
        val sources = listOf("http://a", "http://b")
        assertEquals(sources, EpgSources.parse(EpgSources.join(sources)))
    }
}
