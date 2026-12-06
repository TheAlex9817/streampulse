package com.iptvplayer.core.data.parser

import java.io.InputStream

/**
 * Reads until [buffer] is full or the stream ends, returning the bytes read.
 *
 * A socket is free to answer a read with fewer bytes than asked for, so a single
 * `read` is not enough to sniff a file header: a gzip guide delivered one byte
 * at a time would otherwise be mistaken for plain XML.
 */
internal fun InputStream.readFully(buffer: ByteArray): Int {
    var total = 0
    while (total < buffer.size) {
        val read = read(buffer, total, buffer.size - total)
        if (read <= 0) break
        total += read
    }
    return total
}
