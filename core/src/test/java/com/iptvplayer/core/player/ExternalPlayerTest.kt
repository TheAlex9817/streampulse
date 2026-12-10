package com.iptvplayer.core.player

import org.junit.Assert.assertEquals
import org.junit.Test

class ExternalPlayerTest {

    @Test
    fun `the mime type comes from the extension`() {
        assertEquals("application/x-mpegURL", ExternalPlayer.mimeTypeFor("http://h/live.m3u8?token=1"))
        assertEquals("video/mp2t", ExternalPlayer.mimeTypeFor("http://h/live.ts"))
        assertEquals("video/mp4", ExternalPlayer.mimeTypeFor("http://h/movie.mp4"))
        assertEquals("video/x-matroska", ExternalPlayer.mimeTypeFor("http://h/ep.mkv"))
    }

    @Test
    fun `an unknown extension falls back to any video`() {
        assertEquals("video/*", ExternalPlayer.mimeTypeFor("http://h/stream/42"))
    }
}
