package com.iptvplayer.core.common

import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Fills the archive URL templates providers ship (`catchup-source`).
 *
 * Supported variables (case-insensitive, `{name}` or `${name}`):
 * `{utc}`/`{start}`, `{utcend}`/`{end}`, `{timestamp}`/`{current_utc}`,
 * `{start_iso}`, `{end_iso}`, `{now_iso}`, `{offset}`, `{duration}` (seconds),
 * `{durmin}`, the `start-*`/`end-*` parts (year, mon, day, hour, min, sec),
 * `{login}`, `{password}`, `{token}`, `{catchup-id}`.
 *
 * A time variable accepts a shift after a colon: `{utc:-5m}`, `{start:+1h}`,
 * with `m` minutes, `h` hours, `d` days or a plain number of seconds.
 * An unknown variable is left untouched instead of becoming an empty string.
 */
object CatchupTemplate {

    private val TOKEN = Regex("\\\$?\\{([\\w-]+)(?::([^}]+))?\\}")
    private val SHIFT = Regex("^[+-]?\\d+[mhd]?$", RegexOption.IGNORE_CASE)

    fun expand(
        template: String,
        startUtcMs: Long,
        endUtcMs: Long,
        nowUtcMs: Long,
        channel: String = "",
        id: String = "",
        login: String = "",
        password: String = "",
        token: String = "",
    ): String {
        val start = startUtcMs / 1000
        val end = endUtcMs / 1000
        val now = nowUtcMs / 1000
        return TOKEN.replace(template) { match ->
            val name = match.groupValues[1].lowercase().replace('_', '-')
            val suffix = match.groupValues[2].takeIf { it.isNotEmpty() }
            // A colon suffix is a time shift ("-5m") or a date pattern
            // ("yyyyMMdd") depending on its shape.
            val shift = suffix?.takeIf { SHIFT.matches(it) }?.let(::shiftSeconds) ?: 0L
            val pattern = suffix?.takeIf { !SHIFT.matches(it) }
            when (name) {
                "utc", "start" -> render(start, shift, pattern)
                "utcend", "end" -> render(end, shift, pattern)
                "timestamp", "current-utc", "lutc", "now" -> render(now, shift, pattern)
                "start-iso" -> iso(start + shift)
                "end-iso" -> iso(end + shift)
                "now-iso" -> iso(now + shift)
                "offset" -> (now - start).toString()
                "duration" -> (end - start).coerceAtLeast(0).toString()
                "durmin" -> ((end - start).coerceAtLeast(0) / 60).toString()
                "channel" -> channel
                "id" -> id
                "login" -> login
                "password" -> password
                "token", "key" -> token
                "catchup-id" -> ""
                else -> part(name, start, end) ?: match.value
            }
        }
    }

    /** `{start-year}` and friends, in the device time zone. */
    private fun part(name: String, start: Long, end: Long): String? {
        val (epoch, suffix) = when {
            name.startsWith("start-") -> start to name.removePrefix("start-")
            name.startsWith("end-") -> end to name.removePrefix("end-")
            else -> return null
        }
        val time = Instant.ofEpochSecond(epoch).atZone(ZoneId.systemDefault())
        return when (suffix) {
            "year" -> time.year.toString()
            // ASCII digits: this is a URL fragment, not prose. The default
            // locale would emit Arabic-Indic digits under ar/fa and break it.
            "mon" -> "%02d".format(Locale.US, time.monthValue)
            "day" -> "%02d".format(Locale.US, time.dayOfMonth)
            "hour" -> "%02d".format(Locale.US, time.hour)
            "min" -> "%02d".format(Locale.US, time.minute)
            "sec" -> "%02d".format(Locale.US, time.second)
            else -> null
        }
    }

    private fun iso(epochSeconds: Long): String =
        DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochSecond(epochSeconds))

    /** Epoch seconds, or the same instant formatted with a provider pattern. */
    private fun render(epoch: Long, shift: Long, pattern: String?): String {
        val value = epoch + shift
        if (pattern == null) return value.toString()
        return runCatching {
            DateTimeFormatter.ofPattern(pattern).withZone(ZoneOffset.UTC).format(Instant.ofEpochSecond(value))
        }.getOrElse { value.toString() }
    }

    /** "+1h", "-5m", "1d", "+90" (seconds) or a malformed value (no shift). */
    private fun shiftSeconds(raw: String): Long {
        val text = raw.trim()
        if (text.isEmpty()) return 0L
        val sign = if (text.startsWith("-")) -1 else 1
        val body = text.removePrefix("+").removePrefix("-")
        val multiplier = when (body.lastOrNull()?.lowercaseChar()) {
            'm' -> 60L
            'h' -> 3_600L
            'd' -> 86_400L
            else -> return text.toLongOrNull() ?: 0L
        }
        val number = body.dropLast(1).toLongOrNull() ?: return 0L
        return sign * number * multiplier
    }

    /**
     * A provider template is sometimes a path (`/timeshift/...`) or
     * protocol-relative (`//cdn/...`) instead of a full URL: resolve it against
     * the live stream URL.
     */
    fun absolute(expanded: String, liveUrl: String): String {
        if (expanded.startsWith("http://", true) || expanded.startsWith("https://", true)) return expanded
        return runCatching { java.net.URI(liveUrl).resolve(expanded).toString() }.getOrDefault(expanded)
    }

    /**
     * Whether the guide can offer archive playback for [program]: the channel
     * has a template, the programme already started, and it is not older than
     * the archive the provider keeps ([Stream.catchupDays], 0 = unknown).
     */
    fun isAvailable(stream: Stream, program: EpgProgram, nowUtcMs: Long): Boolean {
        if (stream.catchupSource.isNullOrBlank() && stream.catchupType.isNullOrBlank()) return false
        if (program.startUtc >= nowUtcMs) return false
        if (stream.catchupDays > 0 && program.startUtc < nowUtcMs - stream.catchupDays * DAY_MS) return false
        return true
    }

    private const val DAY_MS = 86_400_000L
}
