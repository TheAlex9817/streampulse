package com.iptvplayer.core.common

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Formatting of durations, countdowns and relative day labels.
 *
 * All of these are pure arithmetic on epoch milliseconds rendered in the device
 * zone, so they run on the JVM. Noon keeps the day labels stable near midnight.
 */
class TimeFormatTest {

    private val minute = 60_000L
    private val hour = 60 * minute

    private fun noon(day: LocalDate): Long =
        day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun `duration renders minutes, hours and both`() {
        assertEquals("0m", TimeFormat.duration(0L, 59_000L))
        assertEquals("1m", TimeFormat.duration(0L, minute))
        assertEquals("59m", TimeFormat.duration(0L, 59 * minute))
        assertEquals("1h", TimeFormat.duration(0L, hour))
        assertEquals("1h 30m", TimeFormat.duration(0L, hour + 30 * minute))
    }

    @Test
    fun `duration never goes negative`() {
        assertEquals("0m", TimeFormat.duration(hour, 0L))
    }

    @Test
    fun `countdown shows now for a programme that already started`() {
        val now = 1_000_000L
        assertEquals("now", TimeFormat.minutesUntil(now - hour, now))
        assertEquals("now", TimeFormat.minutesUntil(now + 59_000L, now))
    }

    @Test
    fun `countdown renders an exact hour without a zero minutes suffix`() {
        val now = 1_000_000L
        assertEquals("1m", TimeFormat.minutesUntil(now + minute, now))
        assertEquals("59m", TimeFormat.minutesUntil(now + 59 * minute, now))
        assertEquals("1h", TimeFormat.minutesUntil(now + hour, now))
        assertEquals("2h", TimeFormat.minutesUntil(now + 2 * hour, now))
    }

    @Test
    fun `countdown keeps the minutes when they are not zero`() {
        val now = 1_000_000L
        assertEquals("1h 30m", TimeFormat.minutesUntil(now + hour + 30 * minute, now))
        assertEquals("1h 1m", TimeFormat.minutesUntil(now + hour + minute, now))
    }

    @Test
    fun `clock renders a playback offset`() {
        assertEquals("0:00", TimeFormat.clock(0))
        assertEquals("1:05", TimeFormat.clock(65_000))
        assertEquals("1:02:03", TimeFormat.clock(3_723_000))
        // Negative or sub-second offsets never render garbage.
        assertEquals("0:00", TimeFormat.clock(-5_000))
    }

    @Test
    fun `relative day labels in English`() {
        val today = LocalDate.now()
        assertEquals("Today", TimeFormat.dayLabel(noon(today)))
        assertEquals("Tomorrow", TimeFormat.dayLabel(noon(today.plusDays(1))))
        assertEquals("Yesterday", TimeFormat.dayLabel(noon(today.minusDays(1))))
    }
}
