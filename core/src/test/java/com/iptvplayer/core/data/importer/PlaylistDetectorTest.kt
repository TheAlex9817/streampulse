package com.iptvplayer.core.data.importer

import com.iptvplayer.core.data.model.PlaylistType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaylistDetectorTest {

    @Test
    fun `empty url returns null`() {
        assertNull(PlaylistDetector.detect("", "u", "p"))
        assertNull(PlaylistDetector.detect("   ", "u", "p"))
    }

    @Test
    fun `xtream api link detected`() {
        val d = PlaylistDetector.detect("http://example.com/player_api.php?username=a&password=b", null, null)
        assertEquals(PlaylistType.XTREAM, d?.type)
        assertEquals("a", d?.username)
        assertEquals("b", d?.password)
    }

    @Test
    fun `m3u file detected`() {
        val d = PlaylistDetector.detect("http://example.com/list.m3u8", null, null)
        assertEquals(PlaylistType.M3U, d?.type)
    }

    @Test
    fun `stalker portal with mac detected`() {
        val d = PlaylistDetector.detect("http://example.com/c/", "AA:BB:CC:DD:EE:FF", "pass")
        assertEquals(PlaylistType.STALKER, d?.type)
    }

    @Test
    fun `m3u link with credentials stays an m3u`() {
        val d = PlaylistDetector.detect("http://example.com/list.m3u8", "u", "p")
        assertEquals(PlaylistType.M3U, d?.type)
        assertEquals("http://example.com/list.m3u8", d?.normalisedUrl)
    }

    @Test
    fun `suggested name ignores credentials embedded in the url`() {
        val d = PlaylistDetector.detect("http://user:pass@example.com/c/", "AA:BB:CC:DD:EE:FF", "x")
        assertEquals(PlaylistType.STALKER, d?.type)
        assertEquals("example.com", d?.suggestedName)
    }

    @Test
    fun `suggested name keeps an ipv6 host in brackets`() {
        val d = PlaylistDetector.detect("http://[2001:db8::1]:8080/c/", "AA:BB:CC:DD:EE:FF", null)
        assertEquals(PlaylistType.STALKER, d?.type)
        assertEquals("[2001:db8::1]", d?.suggestedName)
    }
}