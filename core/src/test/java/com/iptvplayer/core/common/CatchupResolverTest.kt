package com.iptvplayer.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatchupResolverTest {

    private val start = 1_700_000_000_000L
    private val end = start + 45 * 60_000L
    private val now = start + 10 * 60_000L
    private val startSec = start / 1000
    private val endSec = end / 1000
    private val nowSec = now / 1000

    private fun resolve(
        type: String?,
        live: String = "http://host/live/u/p/1.ts",
        source: String? = null,
        login: String = "u",
        password: String = "p",
    ) = CatchupResolver.resolve(
        type = type,
        liveUrl = live,
        source = source,
        startUtcMs = start,
        endUtcMs = end,
        nowUtcMs = now,
        login = login,
        password = password,
    )

    @Test
    fun `no type and no source falls back to shift`() {
        assertEquals("http://host/live/u/p/1.ts?utc=$startSec&lutc=$nowSec", resolve(null))
    }

    @Test
    fun `shift keeps an existing query`() {
        assertEquals(
            "http://host/live.ts?x=1&utc=$startSec&lutc=$nowSec",
            resolve("shift", live = "http://host/live.ts?x=1"),
        )
    }

    @Test
    fun `archive and timeshift add their own parameters`() {
        assertEquals(
            "http://h/s?archive=$startSec&archive_end=$endSec",
            resolve("archive", live = "http://h/s"),
        )
        assertEquals(
            "http://h/s?timeshift=$startSec&timenow=$nowSec",
            resolve("timeshift", live = "http://h/s"),
        )
    }

    @Test
    fun `default fills the source`() {
        assertEquals(
            "http://h/arc?from=$startSec&to=$endSec",
            resolve("default", source = "http://h/arc?from={utc}&to={utcend}"),
        )
    }

    @Test
    fun `append puts the source after the stream url`() {
        assertEquals(
            "http://h/live.ts?token=abc&start=$startSec",
            resolve("append", live = "http://h/live.ts", source = "?token=abc&start={utc}"),
        )
    }

    @Test
    fun `flussonic rewrites the last path segment per mode`() {
        assertEquals(
            "http://h/chan/archive-$startSec-2700.m3u8",
            resolve("flussonic-hls", live = "http://h/chan/index.m3u8"),
        )
        assertEquals(
            "http://h/chan/timeshift_abs-$startSec.m3u8",
            resolve("flussonic", live = "http://h/chan/other.m3u8"),
        )
        assertEquals(
            "http://h/chan/archive-$startSec-2700.mpd",
            resolve("flussonic", live = "http://h/chan/manifest.mpd"),
        )
        assertEquals(
            "http://h/chan/timeshift_abs-$startSec.ts",
            resolve("fs", live = "http://h/chan/1.ts"),
        )
    }

    @Test
    fun `xc builds the panel timeshift endpoint`() {
        val url = resolve("xc", live = "http://host:8080/live/u/p/123.ts")
        assertTrue(url!!.startsWith("http://host:8080/streaming/timeshift.php?username=u&password=p&stream=123"))
        assertTrue(url.contains("&duration=45"))
    }

    @Test
    fun `an unknown type is not guessed`() {
        assertNull(resolve("mystery", source = "http://h/arc"))
    }
}
