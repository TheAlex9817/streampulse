package com.iptvplayer.core.data.parser

import java.io.InputStream

/**
 * Reads an Enigma2 bouquet (`.tv`), the channel list exported by set-top
 * receivers: `#SERVICE` lines plus `#NAME` grouping lines.
 *
 * The service line is `reference:URL:Name`, where the URL is often
 * percent-encoded (`http%3a//host/stream`). Only entries with a URL are kept.
 */
object Enigma2Parser {

    fun parse(input: InputStream, onEntry: (M3uEntry) -> Unit): M3uHeader {
        var group: String? = null
        input.bufferedReader().forEachLine { raw ->
            val line = raw.trim()
            when {
                line.startsWith("#NAME") ->
                    group = line.removePrefix("#NAME").trim().ifBlank { null }

                line.startsWith("#SERVICE ") -> service(line.removePrefix("#SERVICE ").trim())
                    ?.let { (url, name) ->
                        onEntry(
                            M3uEntry(
                                name = name.ifBlank { nameFromStreamUrl(url) },
                                url = url,
                                group = group,
                            ),
                        )
                    }
            }
        }
        return M3uHeader()
    }

    /** Splits `reference:URL:Name` into (url, name), or null without a URL. */
    internal fun service(body: String): Pair<String, String>? {
        val lower = body.lowercase()
        val marker = URL_MARKERS.firstOrNull { lower.contains(it) } ?: return null
        val tail = body.substring(lower.indexOf(marker))

        // The name follows the last colon; the URL keeps its own colons.
        val cut = tail.lastIndexOf(':')
        val candidateName = if (cut >= 0) tail.substring(cut + 1) else ""
        val (rawUrl, name) = if (cut >= 0 && candidateName.isNotBlank() && '/' !in candidateName) {
            tail.substring(0, cut) to candidateName
        } else {
            tail to ""
        }

        val url = percentDecode(rawUrl.trim())
        if (url.isBlank()) return null
        return url to name.trim()
    }

    /**
     * Percent-decodes into bytes and reads the result as UTF-8.
     *
     * Decoding each escape straight to a `Char` mangles anything non-ASCII:
     * `%C3%A9` is the two bytes of "é", not two characters.
     */
    private fun percentDecode(value: String): String {
        if ('%' !in value) return value
        var out = ByteArray(value.length)
        var size = 0
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '%' && i + 2 < value.length) {
                val hi = hexDigit(value[i + 1])
                val lo = hexDigit(value[i + 2])
                if (hi >= 0 && lo >= 0) {
                    if (size >= out.size) out = out.copyOf(maxOf(out.size * 2, size + 1))
                    out[size++] = ((hi shl 4) or lo).toByte()
                    i += 3
                    continue
                }
            }
            val code = c.code
            when {
                code < 0x80 -> {
                    if (size >= out.size) out = out.copyOf(maxOf(out.size * 2, size + 1))
                    out[size++] = code.toByte()
                }
                code < 0x800 -> {
                    if (size + 2 > out.size) out = out.copyOf(maxOf(out.size * 2, size + 2))
                    out[size++] = (0xC0 or (code shr 6)).toByte()
                    out[size++] = (0x80 or (code and 0x3F)).toByte()
                }
                Character.isHighSurrogate(c) && i + 1 < value.length &&
                    Character.isLowSurrogate(value[i + 1]) -> {
                    if (size + 4 > out.size) out = out.copyOf(maxOf(out.size * 2, size + 4))
                    val codePoint = Character.toCodePoint(c, value[i + 1])
                    out[size++] = (0xF0 or (codePoint shr 18)).toByte()
                    out[size++] = (0x80 or ((codePoint shr 12) and 0x3F)).toByte()
                    out[size++] = (0x80 or ((codePoint shr 6) and 0x3F)).toByte()
                    out[size++] = (0x80 or (codePoint and 0x3F)).toByte()
                    i++
                }
                else -> {
                    if (size + 3 > out.size) out = out.copyOf(maxOf(out.size * 2, size + 3))
                    out[size++] = (0xE0 or (code shr 12)).toByte()
                    out[size++] = (0x80 or ((code shr 6) and 0x3F)).toByte()
                    out[size++] = (0x80 or (code and 0x3F)).toByte()
                }
            }
            i++
        }
        return String(out, 0, size, Charsets.UTF_8)
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    private val URL_MARKERS = listOf(
        "http%3a", "https%3a", "http://", "https://", "rtmp://", "rtsp://", "udp://", "rtp://",
    )
}
