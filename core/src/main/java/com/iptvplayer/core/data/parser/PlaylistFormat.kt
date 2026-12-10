package com.iptvplayer.core.data.parser

import java.io.BufferedInputStream
import java.io.InputStream

/**
 * Sniffs the first bytes of a playlist and hands it to the right parser.
 *
 * Providers ship the same list as M3U, XSPF, OTC JSON or an Enigma2 bouquet,
 * and the URL rarely says which. Anything unrecognised is read as M3U, which
 * is the de-facto common format.
 */
object PlaylistFormat {

    private const val PREFIX = 8 * 1024

    fun parse(input: InputStream, onEntry: (M3uEntry) -> Unit): M3uHeader {
        val buffered = if (input is BufferedInputStream) input else BufferedInputStream(input, 1 shl 16)
        buffered.mark(PREFIX + 1)
        val prefix = ByteArray(PREFIX)
        // One read can return a single byte on a socket: fill the prefix.
        var total = 0
        while (total < PREFIX) {
            val read = runCatching { buffered.read(prefix, total, PREFIX - total) }.getOrDefault(-1)
            if (read <= 0) break
            total += read
        }
        buffered.reset()
        val head = if (total > 0) {
            String(prefix, 0, total, Charsets.UTF_8)
                .trimStart('\uFEFF', ' ', '\t', '\n', '\r')
                .take(1024)
        } else {
            ""
        }
        return when {
            head.startsWith("{") -> OtcJsonParser.parse(buffered, onEntry)
            head.contains("<playlist") -> XspfParser.parse(buffered, onEntry)
            head.contains("#SERVICE") || head.startsWith("#NAME") -> Enigma2Parser.parse(buffered, onEntry)
            else -> M3uParser().parse(buffered, onEntry)
        }
    }
}
