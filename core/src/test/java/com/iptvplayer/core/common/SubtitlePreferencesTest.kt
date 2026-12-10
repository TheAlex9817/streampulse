package com.iptvplayer.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitlePreferencesTest {

    @Test
    fun `the colour is a real opaque argb`() {
        assertEquals(0xFFFFFFFFL, SubtitleColor.White.argb)
        assertEquals(0xFFFFFF00L, SubtitleColor.Yellow.argb)
    }

    @Test
    fun `the language comes from the last token of the name`() {
        assertEquals("es", SubtitleFile.languageFrom("Show.es.srt"))
        assertEquals("en", SubtitleFile.languageFrom("movie_EN.vtt"))
        assertNull(SubtitleFile.languageFrom("Show.srt"))
        assertNull(SubtitleFile.languageFrom("Show.HD.srt"))
    }

    @Test
    fun `the mime type comes from the extension`() {
        assertEquals("application/x-subrip", SubtitleFile.mimeType("a.srt"))
        assertEquals("text/vtt", SubtitleFile.mimeType("a.VTT"))
        assertEquals("text/x-ssa", SubtitleFile.mimeType("a.ass"))
        assertNull(SubtitleFile.mimeType("a.bin"))
    }
}
