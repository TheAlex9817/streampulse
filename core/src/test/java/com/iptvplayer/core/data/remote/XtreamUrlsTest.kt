package com.iptvplayer.core.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XtreamUrlsTest {

    @Test
    fun `normalise bare host`() {
        val e = XtreamUrls.normalise("example.com:8080", "u", "p")
        assertEquals("http://example.com:8080", e?.baseUrl)
        assertEquals("u", e?.username)
        assertEquals("p", e?.password)
    }

    @Test
    fun `normalise player_api php strips script`() {
        val e = XtreamUrls.normalise("http://example.com:8080/player_api.php?username=a&password=b", null, null)
        assertEquals("http://example.com:8080", e?.baseUrl)
        assertEquals("a", e?.username)
        assertEquals("b", e?.password)
    }

    @Test
    fun `normalise credentials override query`() {
        val e = XtreamUrls.normalise("http://example.com/player_api.php?username=q&password=q", "U", "P")
        assertEquals("U", e?.username)
        assertEquals("P", e?.password)
    }

    @Test
    fun `isPlaylistFile`() {
        assertTrue(XtreamUrls.isPlaylistFile("http://x/y.m3u8?z=1"))
        assertTrue(XtreamUrls.isPlaylistFile("http://x/y.m3u"))
        assertFalse(XtreamUrls.isPlaylistFile("http://x/y.mp4"))
    }

    @Test
    fun `normalise empty returns null`() {
        assertNull(XtreamUrls.normalise("", "u", "p"))
    }

    @Test
    fun `normalise missing host returns null`() {
        assertNull(XtreamUrls.normalise("not a url", null, null))
    }

    @Test
    fun `normalise accepts an uppercase scheme`() {
        val e = XtreamUrls.normalise("HTTPS://example.com:8443/player_api.php?username=a&password=b", null, null)

        assertEquals("https://example.com:8443", e?.baseUrl)
        assertEquals("a", e?.username)
        assertEquals("b", e?.password)
    }
}