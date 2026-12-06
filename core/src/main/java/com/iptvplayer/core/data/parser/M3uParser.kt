package com.iptvplayer.core.data.parser

import com.iptvplayer.core.data.model.StreamKind
import kotlinx.serialization.Serializable
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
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
                    val entry = parseExtInf(line)
                    // A #EXTGRP or #EXTVLCOPT line written before the entry still
                    // applies to it, the same way it does after it.
                    pending = entry.copy(
                        group = entry.group ?: pending?.group,
                        userAgent = entry.userAgent ?: pending?.userAgent,
                        referrer = entry.referrer ?: pending?.referrer,
                    )
                }

                line.startsWith("#EXTGRP:", ignoreCase = true) -> {
                    val group = line.substringAfter(':').trim().ifEmpty { null }
                    pending = (pending ?: PendingEntry(name = "")).copy(group = group)
                }

                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substringAfter(':').trim()
                    val value = opt.substringAfter('=', "").trim()
                    if (value.isNotEmpty()) {
                        pending = when (opt.substringBefore('=').trim().lowercase()) {
                            "http-user-agent" -> (pending ?: PendingEntry(name = "")).copy(userAgent = value)
                            "http-referrer" -> (pending ?: PendingEntry(name = "")).copy(referrer = value)
                            else -> pending
                        }
                    }
                }

                // Vendor directives (#KODIPROP, #EXT-X-*, #PLAYLIST, ...) do not
                // affect playback in ExoPlayer, so they are skipped.
                line.startsWith("#") -> Unit

                else -> {
                    buildEntry(pending, line)?.let(onEntry)
                    pending = null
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

    private fun guessNameFromUrl(url: String): String {
        val tail = url.substringBefore('?').trimEnd('/').substringAfterLast('/')
        return tail.substringBeforeLast('.').ifBlank { url }
    }

    private fun detectCharset(input: InputStream): Pair<InputStream, Charset> {
        val buffered = if (input is BufferedInputStream) input else BufferedInputStream(input, BUFFER_SIZE)
        buffered.mark(BUFFER_SIZE)
        val sample = ByteArray(BUFFER_SIZE)
        val read = runCatching { buffered.readFully(sample) }.getOrDefault(-1)
        buffered.reset()
        if (read <= 0) return buffered to Charsets.UTF_8
        val bytes = if (read < sample.size) sample.copyOf(read) else sample
        val charset = if (isValidUtf8(bytes)) Charsets.UTF_8 else Charset.forName("windows-1252")
        return buffered to charset
    }

    private fun isValidUtf8(bytes: ByteArray): Boolean {
        // The sampling window can cut a multi-byte character in half, so the last
        // few bytes are excluded from the test.
        val usable = if (bytes.size > 4) bytes.size - 4 else bytes.size
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes, 0, usable))
            true
        } catch (_: CharacterCodingException) {
            false
        }
    }

    companion object {
        private const val BUFFER_SIZE = 1 shl 16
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
