package com.iptvplayer.core.player

import androidx.media3.common.MimeTypes
import com.iptvplayer.core.player.timeshift.LiveWindow
import com.iptvplayer.core.player.timeshift.TimeshiftSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which URL and container the player is told to open for one attempt. */
class PlaybackSourceTest {

    private fun source(
        state: LiveWindow,
        hasSegments: Boolean = true,
    ) = TimeshiftSource(
        playlistUrl = "http://127.0.0.1:9000/index.m3u8",
        upstreamUrl = "http://panel/live/1.ts",
        state = state,
        hasSegments = hasSegments,
    )

    @Test
    fun `a serving proxy is opened as HLS, whatever the ladder said`() {
        val chosen = playbackSource(
            source = source(LiveWindow.Live),
            attempt = PlaybackAttempt("http://panel/live/1.ts", MimeTypes.VIDEO_MP2T),
            fallbackUrl = "http://panel/live/1.ts",
        )
        assertEquals("http://127.0.0.1:9000/index.m3u8", chosen.url)
        assertEquals(MimeTypes.APPLICATION_M3U8, chosen.mimeHint)
    }

    @Test
    fun `a proxy that failed before its first segment falls back to the direct upstream`() {
        val failed = source(LiveWindow.Failed, hasSegments = false)
        assertFalse(failed.servesProxy)
        val chosen = playbackSource(
            source = failed,
            attempt = PlaybackAttempt("http://panel/live/1.ts", MimeTypes.VIDEO_MP2T),
            fallbackUrl = "http://panel/live/1.ts",
        )
        assertEquals("http://panel/live/1.ts", chosen.url)
        assertEquals(MimeTypes.VIDEO_MP2T, chosen.mimeHint)
    }

    @Test
    fun `the ladder can then try real alternatives with their own hints`() {
        val failed = source(LiveWindow.Failed, hasSegments = false)
        val alternative = PlaybackAttempt("http://backup/2.m3u8", MimeTypes.APPLICATION_M3U8)
        val chosen = playbackSource(failed, alternative, fallbackUrl = "http://panel/live/1.ts")
        assertEquals("http://backup/2.m3u8", chosen.url)
        assertEquals(MimeTypes.APPLICATION_M3U8, chosen.mimeHint)
    }

    @Test
    fun `a proxy that already had segments stays on the loopback window`() {
        val failedWithBuffer = source(LiveWindow.Failed, hasSegments = true)
        assertTrue(failedWithBuffer.servesProxy)
        val chosen = playbackSource(
            source = failedWithBuffer,
            attempt = PlaybackAttempt("http://panel/live/1.ts", MimeTypes.VIDEO_MP2T),
            fallbackUrl = "http://panel/live/1.ts",
        )
        assertEquals(failedWithBuffer.playlistUrl, chosen.url)
    }

    @Test
    fun `without the proxy the attempt keeps its own hint`() {
        val chosen = playbackSource(
            source = null,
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

    @Test
    fun `cast always uses the original upstream, never loopback`() {
        val direct = castSource(
            PlaybackAttempt("http://panel/live/1.ts", MimeTypes.VIDEO_MP2T),
            fallbackUrl = "http://panel/live/1.ts",
        )
        assertEquals("http://panel/live/1.ts", direct.url)
        assertEquals(MimeTypes.VIDEO_MP2T, direct.mimeHint)
        val fallback = castSource(null, "http://panel/live/1.ts")
        assertEquals("http://panel/live/1.ts", fallback.url)
    }
}
