package com.iptvplayer.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import java.time.Instant
import java.util.Locale
import java.util.TimeZone

class CatchupTemplateTest {

    private val start = Instant.parse("2026-10-17T18:30:00Z").toEpochMilli()
    private val end = start + 45 * 60_000L
    private val now = Instant.parse("2026-10-17T19:05:00Z").toEpochMilli()

    private fun expand(template: String) = CatchupTemplate.expand(
        template = template,
        startUtcMs = start,
        endUtcMs = end,
        nowUtcMs = now,
        channel = "one.news",
        id = "1234",
    )

    @Test
    fun `epoch tokens expand to seconds`() {
        assertEquals(
            "${start / 1000}&${now / 1000}",
            expand("{utc}&{lutc}"),
        )
        assertEquals(end / 1000, expand("{end}").toLong())
    }

    @Test
    fun `start is an alias of utc`() {
        assertEquals(expand("{utc}"), expand("{start}"))
    }

    @Test
    fun `a pattern formats the epoch in UTC`() {
        assertEquals("20261017183000", expand("{start:yyyyMMddHHmmss}"))
        assertEquals("2026-10-17:18-30", expand("{start:yyyy-MM-dd:HH-mm}"))
    }

    @Test
    fun `duration is in seconds and durmin in minutes`() {
        assertEquals("2700", expand("{duration}"))
        assertEquals("45", expand("{durmin}"))
    }

    @Test
    fun `channel and id come from the stream`() {
        assertEquals("one.news/1234", expand("{channel}/{id}"))
    }

    @Test
    fun `an unknown token is left untouched`() {
        assertEquals("x-{provider}-y", expand("x-{provider}-y"))
    }

    @Test
    fun `a realistic provider template keeps its query`() {
        assertEquals(
            "http://host/play/one.news?start=${start / 1000}&now=${now / 1000}&len=45",
            expand("http://host/play/{channel}?start={utc}&now={lutc}&len={durmin}"),
        )
    }

    @Test
    fun `a malformed pattern falls back to the epoch`() {
        assertEquals("${start / 1000}", expand("{start:not-a-pattern-qq}"))
    }

    @Test
    fun `a path template is resolved against the live url`() {
        val base = "http://host:8080/live/user/pass/1.ts"
        assertEquals("http://host:8080/timeshift/x", CatchupTemplate.absolute("/timeshift/x", base))
        assertEquals("http://cdn.example/x", CatchupTemplate.absolute("//cdn.example/x", base))
        assertEquals("https://full.example/x", CatchupTemplate.absolute("https://full.example/x", base))
    }

    private fun stream(catchupSource: String?, days: Int = 0) = Stream(
        playlistId = 1,
        uid = "uid",
        name = "Channel",
        streamUrl = "http://host/live.ts",
        catchupSource = catchupSource,
        catchupDays = days,
    )

    private fun program(startUtc: Long) = EpgProgram(
        playlistId = 1,
        xmltvChannelId = "one.news",
        title = "Show",
        startUtc = startUtc,
        endUtc = startUtc + 60_000,
    )

    @Test
    fun `catch-up is offered only for a started programme with a template`() {
        val now = start
        assertTrue(CatchupTemplate.isAvailable(stream("http://x/{utc}"), program(start - 60_000), now))
        assertEquals(false, CatchupTemplate.isAvailable(stream(null), program(start - 60_000), now))
        assertEquals(false, CatchupTemplate.isAvailable(stream("http://x/{utc}"), program(start + 60_000), now))
    }

    @Test
    fun `catch-up respects the archive window in days`() {
        val now = start
        val twoDaysAgo = now - 2 * 86_400_000L
        assertEquals(false, CatchupTemplate.isAvailable(stream("http://x/{utc}", days = 1), program(twoDaysAgo), now))
        assertTrue(CatchupTemplate.isAvailable(stream("http://x/{utc}", days = 7), program(twoDaysAgo), now))
    }

    @Test
    fun `time parts use ascii digits under an arabic locale`() {
        val previousLocale = Locale.getDefault()
        val previousZone = TimeZone.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            // A provider template is a URL fragment, not prose: it must stay ASCII.
            assertEquals("18", expand("{start-hour}"))
            assertEquals("30", expand("{start-min}"))
        } finally {
            Locale.setDefault(previousLocale)
            TimeZone.setDefault(previousZone)
        }
    }
}
