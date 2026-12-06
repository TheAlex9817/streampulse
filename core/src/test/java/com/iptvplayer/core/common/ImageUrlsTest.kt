package com.iptvplayer.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageUrlsTest {

    @Test
    fun `trims a clean https url`() {
        assertEquals(
            "https://image.tmdb.org/a.jpg",
            sanitizeImageUrl("  https://image.tmdb.org/a.jpg  "),
        )
    }

    @Test
    fun `drops playlist attributes stored after the url`() {
        assertEquals(
            "https://upload.wikimedia.org/x.svg",
            sanitizeImageUrl("https://upload.wikimedia.org/x.svg tvg-country=ES"),
        )
    }

    @Test
    fun `rejects blank and non http values`() {
        assertNull(sanitizeImageUrl(null))
        assertNull(sanitizeImageUrl("   "))
        assertNull(sanitizeImageUrl("ftp://example.com/logo.png"))
    }

    @Test
    fun `keeps http urls`() {
        assertEquals("http://logo.example.com/a.png", sanitizeImageUrl("http://logo.example.com/a.png"))
    }

    @Test
    fun `rejects a scheme without a host`() {
        assertNull(sanitizeImageUrl("http://"))
        assertNull(sanitizeImageUrl("https:///logo.png"))
    }

    @Test
    fun `drops a leftover quote from a broken attribute`() {
        assertEquals("https://x/y.png", sanitizeImageUrl("https://x/y.png\""))
        assertEquals("https://x/y.png", sanitizeImageUrl("https://x/y.png'"))
    }

    @Test
    fun `drops attributes separated by a tab or newline`() {
        assertEquals(
            "https://upload.wikimedia.org/x.svg",
            sanitizeImageUrl("https://upload.wikimedia.org/x.svg\ttvg-country=ES"),
        )
        assertEquals(
            "https://upload.wikimedia.org/x.svg",
            sanitizeImageUrl("https://upload.wikimedia.org/x.svg\ntvg-country=ES"),
        )
    }
}
