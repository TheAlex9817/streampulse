package com.iptvplayer.core.common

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
 * which is what XMLTV providers expect.
 */
object TimeFormat {

    private val hourMinute = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
    private val dayAndMonth = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
    private val fullDay = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault())

    fun time(epochMillis: Long): String = localDateTime(epochMillis).format(hourMinute)

    /** "18:30 – 19:15" */
    fun range(startUtc: Long, endUtc: Long): String = "${time(startUtc)} – ${time(endUtc)}"

    /** "Today", "Tomorrow" or "Sat 25" for anything further away. */
    fun dayLabel(epochMillis: Long): String {
        val date = localDate(epochMillis)
        val today = LocalDate.now()
        return when (date) {
            today -> "Today"
            today.plusDays(1) -> "Tomorrow"
            today.minusDays(1) -> "Yesterday"
            else -> date.format(dayAndMonth)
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
    fun minutesUntil(epochMillis: Long, now: Long = System.currentTimeMillis()): String {
        val minutes = ((epochMillis - now).coerceAtLeast(0) / 60_000L)
        return when {
            minutes < 1 -> "now"
            minutes < 60 -> "${minutes}m"
            else -> "${minutes / 60}h ${minutes % 60}m"
        }
    }

    fun startOfDay(epochMillis: Long): Long = localDate(epochMillis)
        .atStartOfDay(ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli()

    fun endOfDay(epochMillis: Long): Long = startOfDay(epochMillis) + 86_400_000L - 1

    private fun localDateTime(epochMillis: Long): LocalDateTime =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneId.systemDefault())

    private fun localDate(epochMillis: Long): LocalDate =
        Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate()
}
