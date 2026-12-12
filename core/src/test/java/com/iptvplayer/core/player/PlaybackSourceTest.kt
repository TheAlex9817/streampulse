package com.iptvplayer.core.player

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which URL and container the player is told to open for one attempt. */
class PlaybackSourceTest {

    @Test
    fun `the proxy is opened as HLS, whatever the ladder said`() {
        // The proxy serves a playlist; the hint describes the upstream MPEG-TS.
        // Passing it through made Media3 read the playlist as a TS stream.
        val chosen = playbackSource(
            proxyUri = "http://127.0.0.1:9000/index.m3u8",
            attempt = PlaybackAttempt("http://panel/live/1.ts", MimeTypes.VIDEO_MP2T),
            fallbackUrl = "http://panel/live/1.ts",
        )
        assertEquals("http://127.0.0.1:9000/index.m3u8", chosen.url)
        assertEquals(MimeTypes.APPLICATION_M3U8, chosen.mimeHint)
    }

    @Test
    fun `without the proxy the attempt keeps its own hint`() {
        val chosen = playbackSource(
            proxyUri = null,
            attempt = PlaybackAttempt("http://panel/live/1.ts", MimeTypes.VIDEO_MP2T),
            fallbackUrl = "http://panel/live/1.ts",
        )
        assertEquals("http://panel/live/1.ts", chosen.url)
        assertEquals(MimeTypes.VIDEO_MP2T, chosen.mimeHint)
    }

    @Test
    fun `without an attempt the stream url is sniffed`() {
        val chosen = playbackSource(null, null, "http://panel/live/1.ts")
        assertEquals("http://panel/live/1.ts", chosen.url)
        assertNull(chosen.mimeHint)
    }
}
