package com.iptvplayer.core.data.remote

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The guide times of a panel, which are in the panel's own zone. */
class XtreamTimesTest {

    @Test
    fun `a panel time is read in the panel zone, not as utc`() {
        // 20:00 in Madrid in October is 18:00Z (CEST).
        val madrid = ZoneId.of("Europe/Madrid")
        assertEquals(
            Instant.parse("2026-10-17T18:00:00Z").toEpochMilli(),
            XtreamTimes.parse("2026-10-17 20:00:00", madrid),
        )
    }

    @Test
    fun `without a zone the old utc reading is kept`() {
        assertEquals(
            Instant.parse("2026-10-17T20:00:00Z").toEpochMilli(),
            XtreamTimes.parse("2026-10-17 20:00:00", ZoneOffset.UTC),
        )
    }

    @Test
    fun `a date without a time is midnight in that zone`() {
        assertEquals(
            Instant.parse("2026-10-17T00:00:00Z").toEpochMilli(),
            XtreamTimes.parse("2026-10-17", ZoneOffset.UTC),
        )
    }

    @Test
    fun `rubbish is null`() {
        assertNull(XtreamTimes.parse("n/a", ZoneOffset.UTC))
        assertNull(XtreamTimes.parse(null, ZoneOffset.UTC))
    }

    @Test
    fun `a panel zone name is parsed, and a broken one is ignored`() {
        assertEquals(ZoneId.of("Europe/Madrid"), zoneOf("Europe/Madrid"))
        assertEquals(ZoneId.of("+02:00"), zoneOf("+02:00"))
        assertNull(zoneOf("Mars/Olympus"))
        assertNull(zoneOf("  "))
    }
}
