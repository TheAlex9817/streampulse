package com.iptvplayer.core.ui

import com.iptvplayer.core.R
import com.iptvplayer.core.common.TimeFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Day boundaries of the relative-day labels resolved to string resources. */
class TimeFormatDayLabelTest {

    /** Noon keeps the date stable even when the test runs close to midnight. */
    private fun noon(day: LocalDate): Long =
        day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private val today: LocalDate = LocalDate.now()

    @Test
    fun `today resolves to the today resource`() {
        assertEquals(R.string.time_today, TimeFormat.dayLabelRes(noon(today)))
    }

    @Test
    fun `tomorrow resolves to the tomorrow resource`() {
        assertEquals(R.string.time_tomorrow, TimeFormat.dayLabelRes(noon(today.plusDays(1))))
    }

    @Test
    fun `yesterday resolves to the yesterday resource`() {
        assertEquals(R.string.time_yesterday, TimeFormat.dayLabelRes(noon(today.minusDays(1))))
    }

    @Test
    fun `an older day has no label resource and falls back to a formatted date`() {
        val lastWeek = today.minusDays(7)
        val epochMillis = noon(lastWeek)
        assertNull(TimeFormat.dayLabelRes(epochMillis))
        // The app ships one language, so its dates stay in that language even on
        // a device configured in another: a Spanish month inside an English
        // screen reads as a bug.
        val expected = lastWeek.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))
        assertEquals(expected, TimeFormat.dayLabel(epochMillis))
    }
}
