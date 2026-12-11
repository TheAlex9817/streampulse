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
        val out = java.io.ByteArrayOutputStream(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '%' && i + 2 < value.length) {
                val hex = value.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) {
                    out.write(hex)
                    i += 3
                    continue
                }
            }
            out.write(c.toString().toByteArray(Charsets.UTF_8))
            i++
        }
        return out.toString("UTF-8")
    }

    private val URL_MARKERS = listOf(
        "http%3a", "https%3a", "http://", "https://", "rtmp://", "rtsp://", "udp://", "rtp://",
    )
}
