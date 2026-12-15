package com.iptvplayer.core.common

import android.content.res.Resources
import com.iptvplayer.core.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Time helpers for the guide and the player overlay.
 *
 * Everything is stored in UTC milliseconds and rendered in the device time zone,
 * which is what XMLTV providers expect. Labels named after a day ("Today") are
 * string resources, so they localise like every other user-facing text.
 */
object TimeFormat {

    private val hourMinute = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
    private val dayAndMonth = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val dayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    private val fullDay = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)

    fun time(epochMillis: Long): String = localDateTime(epochMillis).format(hourMinute)

    /** A playback offset as a clock: "1:05", "1:02:03". */
    fun clock(millis: Long): String {
        val totalSeconds = (millis.coerceAtLeast(0L)) / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    /** "14 Oct 2027": a date the viewer can compare, year included. */
    fun date(epochMillis: Long): String = localDateTime(epochMillis).format(dayMonthYear)

    /** "18:30 – 19:15" */
    fun range(startUtc: Long, endUtc: Long): String = "${time(startUtc)} – ${time(endUtc)}"

    /**
     * Resource id of the relative day label ("Today"…), or null when the day is
     * farther away and the caller shows a formatted date instead. Composables
     * resolve it with `stringResource`; non-composables use [dayLabel].
     */
    fun dayLabelRes(epochMillis: Long): Int? = when (relativeDay(epochMillis)) {
        0 -> R.string.time_today
        1 -> R.string.time_tomorrow
        -1 -> R.string.time_yesterday
        else -> null
    }

    /** "Today", "Tomorrow" or "Sat 25", resolved through the app resources. */
    fun dayLabel(epochMillis: Long, resources: Resources): String =
        dayLabelRes(epochMillis)?.let { resources.getString(it) }
            ?: formattedDay(epochMillis)

    /**
     * Same label without resource access, for the callers that cannot resolve
     * the strings: it stays device-English instead. Prefer the overload above.
     */
    fun dayLabel(epochMillis: Long): String = when (relativeDay(epochMillis)) {
        0 -> "Today"
        1 -> "Tomorrow"
        -1 -> "Yesterday"
        else -> formattedDay(epochMillis)
    }

    /** 0 today, 1 tomorrow, -1 yesterday, null for any other day. */
    private fun relativeDay(epochMillis: Long): Int? {
        val date = localDate(epochMillis)
        val today = LocalDate.now()
        return when (date) {
            today -> 0
            today.plusDays(1) -> 1
            today.minusDays(1) -> -1
            else -> null
        }
    }

    fun fullDayLabel(epochMillis: Long): String = localDate(epochMillis).format(fullDay)

    fun duration(startUtc: Long, endUtc: Long): String {
        val minutes = ((endUtc - startUtc) / 60_000L).coerceAtLeast(0)
        val hours = minutes / 60
        val rest = minutes % 60
        return when {
            hours <= 0 -> "${rest}m"
            rest == 0L -> "${hours}h"
            else -> "${hours}h ${rest}m"
        }
    }

    /** "14:05" style countdown for the next programme. */
    fun minutesUntil(epochMillis: Long, now: Long = System.currentTimeMillis()): String =
        countdownLabel(minutesUntilMinutes(epochMillis, now), "now")

    /** Same countdown with a localised "now". */
    fun minutesUntil(epochMillis: Long, resources: Resources, now: Long = System.currentTimeMillis()): String =
        countdownLabel(minutesUntilMinutes(epochMillis, now), resources.getString(R.string.time_now))

    private fun minutesUntilMinutes(epochMillis: Long, now: Long): Long =
        (epochMillis - now).coerceAtLeast(0) / 60_000L

    /** One rendering of a countdown, shared by the plain and the localised overloads. */
    private fun countdownLabel(minutes: Long, nowLabel: String): String = when {
        minutes < 1 -> nowLabel
        minutes < 60 -> "${minutes}m"
        minutes % 60 == 0L -> "${minutes / 60}h"
        else -> "${minutes / 60}h ${minutes % 60}m"
    }

    fun startOfDay(epochMillis: Long): Long = localDate(epochMillis)
        .atStartOfDay(ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli()

    fun endOfDay(epochMillis: Long): Long {
        val zone = ZoneId.systemDefault()
        val nextDayStart = localDate(epochMillis).plusDays(1)
            .atStartOfDay(zone).toInstant().toEpochMilli()
        return nextDayStart - 1
    }

    private fun localDateTime(epochMillis: Long): LocalDateTime =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneId.systemDefault())

    private fun localDate(epochMillis: Long): LocalDate =
        Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate()

    private fun formattedDay(epochMillis: Long): String = localDate(epochMillis).format(dayAndMonth)
}
