package com.iptvplayer.core.data.parser

import com.iptvplayer.core.data.model.StreamKind
import kotlinx.serialization.Serializable
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.Charset
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Header of an M3U file. `url-tvg` / `x-tvg-url` point at the XMLTV guide that
 * matches the channel ids used by the playlist.
 */
data class M3uHeader(
    val epgUrls: List<String> = emptyList(),
    val userAgent: String? = null,
    val referrer: String? = null,
)

/** A single `#EXTINF` block plus the URL that follows it. */
@Serializable
data class M3uEntry(
    val name: String,
    val url: String,
    val kind: StreamKind = StreamKind.LIVE,
    val group: String? = null,
    val tvgId: String? = null,
    val tvgName: String? = null,
    val logoUrl: String? = null,
    val channelNumber: Int? = null,
    val userAgent: String? = null,
    val referrer: String? = null,
    /** Catch-up URL template (`catchup-source`), when the provider ships one. */
    val catchupSource: String? = null,
    /** Days of archive the provider keeps; 0 means unknown or none. */
    val catchupDays: Int = 0,
    /** Archive type (`catchup-type` or a non-URL `catchup`). */
    val catchupType: String? = null,
)

private data class PendingEntry(
    val name: String,
    val group: String? = null,
    val tvgId: String? = null,
    val tvgName: String? = null,
    val logoUrl: String? = null,
    val channelNumber: Int? = null,
    val userAgent: String? = null,
    val referrer: String? = null,
    val catchupSource: String? = null,
    val catchupDays: Int = 0,
    val catchupType: String? = null,
)

/**
 * Streaming M3U / M3U8 playlist parser.
 *
 * Entries are pushed to [onEntry] one by one so a 50k-channel playlist never has
 * to be held in memory twice. Deliberately tolerant: real playlists contain
 * unquoted attributes, blank lines between the `#EXTINF` and the URL, vendor
 * directives and mixed encodings.
 */
@Singleton
class M3uParser @Inject constructor() {

    fun parse(input: InputStream, onEntry: (M3uEntry) -> Unit): M3uHeader {
        val (stream, charset) = detectCharset(input)
        val reader = BufferedReader(InputStreamReader(stream, charset), BUFFER_SIZE)

        var header = M3uHeader()
        var pending: PendingEntry? = null
        // #EXTGRP / #EXTVLCOPT apply to the next URL whether they are written
        // before or after its #EXTINF, so they live apart from the entry: a
        // broken #EXTINF (no URL) must not leak its own attributes forward.
        var directives: PendingEntry? = null
        var firstLine = true

        reader.forEachLine { rawLine ->
            val line = (if (firstLine) rawLine.removePrefix("\uFEFF") else rawLine).trim()
            firstLine = false
            if (line.isEmpty()) return@forEachLine

            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> {
                    // Attributes follow the directive itself. They cannot be split
                    // on ':' because the values (EPG addresses) contain one.
                    val attrs = parseAttributes(line.substring(EXTM3U.length).removePrefix(":"))
                    header = M3uHeader(
                        epgUrls = listOfNotNull(attrs["url-tvg"], attrs["x-tvg-url"], attrs["tvg-url"])
                            .flatMap { it.split(',') }
                            .map { it.trim() }
                            .filter { it.isNotEmpty() },
                        userAgent = attrs["user-agent"] ?: attrs["http-user-agent"],
                        referrer = attrs["referrer"] ?: attrs["http-referrer"],
                    )
                }

                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    pending = parseExtInf(line)
                }

                line.startsWith("#EXTGRP:", ignoreCase = true) -> {
                    val group = line.substringAfter(':').trim().ifEmpty { null }
                    directives = (directives ?: PendingEntry(name = "")).copy(group = group)
                }

                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substringAfter(':').trim()
                    val value = opt.substringAfter('=', "").trim()
                    if (value.isNotEmpty()) {
                        directives = when (opt.substringBefore('=').trim().lowercase()) {
                            "http-user-agent" -> (directives ?: PendingEntry(name = "")).copy(userAgent = value)
                            "http-referrer" -> (directives ?: PendingEntry(name = "")).copy(referrer = value)
                            else -> directives
                        }
                    }
                }

                // Vendor directives (#KODIPROP, #EXT-X-*, #PLAYLIST, ...) do not
                // affect playback in ExoPlayer, so they are skipped.
                line.startsWith("#") -> Unit

                else -> {
                    // Explicit entry attributes win over bare directives.
                    val current = pending
                    val entry = current?.copy(
                        group = current.group ?: directives?.group,
                        userAgent = current.userAgent ?: directives?.userAgent,
                        referrer = current.referrer ?: directives?.referrer,
                    ) ?: directives
                    buildEntry(entry, line)?.let(onEntry)
                    pending = null
                    directives = null
                }
            }
        }
        return header
    }

    private fun parseExtInf(line: String): PendingEntry {
        val body = line.substringAfter(':', "")
        val split = splitName(body)
        val attrsSource = split.attributes
        val attrs = parseAttributes(attrsSource)
        return PendingEntry(
            name = split.name,
            group = attrs["group-title"],
            tvgId = attrs["tvg-id"],
            tvgName = attrs["tvg-name"],
            logoUrl = attrs["tvg-logo"] ?: attrs["logo"],
            channelNumber = (attrs["tvg-chno"] ?: attrs["channel-number"])?.trim()?.toIntOrNull()
                ?: attrs["channel-id"]?.trim()?.toIntOrNull(),
            // `catchup-source` is the explicit template; a bare `catchup` is
            // sometimes a URL too, but also often a type name ("default",
            // "append"), so it only counts when it looks like an address.
            catchupSource = attrs["catchup-source"]
                ?: attrs["catchup"]?.takeIf { it.contains("://") },
            catchupDays = attrs["catchup-days"]?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
            catchupType = attrs["catchup-type"]
                ?: attrs["catchup"]?.takeIf { !it.contains("://") },
        )
    }

    private fun buildEntry(pending: PendingEntry?, url: String): M3uEntry? {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty() || cleanUrl.startsWith("#")) return null
        return M3uEntry(
            name = pending?.name?.takeIf { it.isNotBlank() } ?: guessNameFromUrl(cleanUrl),
            url = cleanUrl,
            kind = classifyKind(cleanUrl),
            group = pending?.group,
            tvgId = pending?.tvgId,
            tvgName = pending?.tvgName,
            logoUrl = pending?.logoUrl,
            channelNumber = pending?.channelNumber,
            userAgent = pending?.userAgent,
            referrer = pending?.referrer,
            catchupSource = pending?.catchupSource,
            catchupDays = pending?.catchupDays ?: 0,
            catchupType = pending?.catchupType,
        )
    }

    /**
     * Splits the `#EXTINF` body into its attribute segment and the display name.
     * The name is whatever follows the first comma that is not inside quotes; the
     * leading `duration` token is dropped from the attribute segment.
     */
    internal fun splitName(body: String): NameAndAttributes {
        // Only the quote that opened a value closes it: an apostrophe inside a
        // double-quoted value ("Kids' TV") is part of the value, not a delimiter.
        var quote: Char? = null
        var index = 0
        var attributesEnd = body.length
        var name = ""
        while (index < body.length) {
            val c = body[index]
            when {
                c == '"' || c == '\'' -> quote = when {
                    quote == null -> c
                    quote == c -> null
                    else -> quote
                }

                c == ',' && quote == null -> {
                    attributesEnd = index
                    name = body.substring(index + 1).trim()
                    break
                }
            }
            index++
        }
        var attributes = body.substring(0, attributesEnd)
        val space = attributes.indexOf(' ')
        if (space >= 0) attributes = attributes.substring(space + 1)
        return NameAndAttributes(attributes.trim(), name)
    }

    private fun guessNameFromUrl(url: String): String = nameFromStreamUrl(url)

    private fun detectCharset(input: InputStream): Pair<InputStream, Charset> {
        val buffered = if (input is BufferedInputStream) input else BufferedInputStream(input, BUFFER_SIZE)
        buffered.mark(MAX_SAMPLE + 1)
        // Read until the first non-ASCII byte (or the cap): an all-ASCII prefix
        // says nothing about the encoding, and a windows-1252 playlist can keep
        // its first accent far past any fixed window.
        val sample = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(BUFFER_SIZE)
        var firstHigh = -1
        var total = 0
        try {
            while (total < MAX_SAMPLE) {
                val read = buffered.read(chunk, 0, minOf(chunk.size, MAX_SAMPLE - total))
                if (read <= 0) break
                if (firstHigh < 0) {
                    for (index in 0 until read) {
                        if (chunk[index].toInt() and 0xFF >= 0x80) {
                            firstHigh = total + index
                            break
                        }
                    }
                }
                sample.write(chunk, 0, read)
                total += read
                // Four bytes past the first high byte complete its UTF-8
                // sequence, so the validator can judge it instead of dropping
                // it as a possibly-truncated tail.
                if (firstHigh >= 0 && total >= firstHigh + 4) break
            }
        } finally {
            buffered.reset()
        }
        if (total == 0) return buffered to Charsets.UTF_8
        val bytes = sample.toByteArray()
        val charset = if (isValidUtf8(bytes)) Charsets.UTF_8 else Charset.forName("windows-1252")
        return buffered to charset
    }

    private fun isValidUtf8(bytes: ByteArray): Boolean {
        // Strict enough as a heuristic: an invalid lead or a missing
        // continuation byte proves the stream is not UTF-8. A sequence cut by
        // the end of the sample is inconclusive and assumed UTF-8.
        var i = 0
        val n = bytes.size
        while (i < n) {
            val b = bytes[i].toInt() and 0xFF
            if (b < 0x80) {
                i++
                continue
            }
            val needed = when {
                b in 0xC2..0xDF -> 1
                b in 0xE0..0xEF -> 2
                b in 0xF0..0xF4 -> 3
                else -> return false
            }
            if (i + needed >= n) return true
            for (k in 1..needed) {
                if (bytes[i + k].toInt() and 0xFF !in 0x80..0xBF) return false
            }
            i += needed + 1
        }
        return true
    }

    companion object {
        private const val BUFFER_SIZE = 1 shl 16

        /** How far the charset probe reads before giving up and assuming UTF-8. */
        private const val MAX_SAMPLE = 1 shl 18
        private const val EXTM3U = "#EXTM3U"

        /**
         * Xtream's `type=m3u_plus` output mixes live, movies and series in one
         * file; the stream path is the only reliable marker.
         */
        fun classifyKind(url: String): StreamKind {
            val path = url.substringAfter("://", url).lowercase()
            return when {
                path.contains("/series/") || path.contains("/serie/") -> StreamKind.SERIES
                path.contains("/movie/") || path.contains("/movies/") || path.contains("/vod/") ->
                    StreamKind.MOVIE
                else -> StreamKind.LIVE
            }
        }

        /**
         * Parses `key="value"`, `key='value'` and bare `key=value` pairs. Tokens
         * without `=` (the leading duration, vendor flags) are skipped.
         */
        fun parseAttributes(input: String): Map<String, String> {
            val out = HashMap<String, String>()
            var i = 0
            val n = input.length
            while (i < n) {
                while (i < n && (input[i] == ' ' || input[i] == ',')) i++
                if (i >= n) break
                val keyStart = i
                while (i < n && input[i] != '=' && input[i] != ' ') i++
                if (i >= n || input[i] != '=') continue
                val key = input.substring(keyStart, i).trim().lowercase()
                i++
                while (i < n && input[i] == ' ') i++
                if (i >= n) break
                val value: String
                val quote = input[i]
                if (quote == '"' || quote == '\'') {
                    i++
                    val end = input.indexOf(quote, i)
                    if (end < 0) {
                        value = input.substring(i)
                        i = n
                    } else {
                        value = input.substring(i, end)
                        i = end + 1
                    }
                } else {
                    var end = i
                    while (end < n && input[end] != ' ' && input[end] != ',') end++
                    value = input.substring(i, end)
                    i = end
                }
                if (key.isNotEmpty() && key.none { it.isWhitespace() }) out[key] = value
            }
            return out
        }

        /** Reads a whole playlist into memory. Convenient for small files and tests. */
        fun readAll(input: InputStream): List<M3uEntry> {
            val entries = ArrayList<M3uEntry>()
            M3uParser().parse(input) { entries += it }
            return entries
        }
    }
}

internal data class NameAndAttributes(val attributes: String, val name: String)
