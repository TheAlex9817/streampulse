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
}