package com.iptvplayer.core.data.remote

import com.iptvplayer.core.data.model.StreamKind
import java.io.IOException
import java.io.InputStream
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The catalogue is streamed, not buffered.
 *
 * These read from an InputStream the way the client does, so a regression to
 * `body.string()` + `parseToJsonElement` shows up here: the guarded stream
 * refuses to be read whole.
 */
class XtreamStreamingTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        allowSpecialFloatingPointValues = true
    }

    /** A stream that fails the moment someone tries to read past [limit] bytes. */
    private class GuardedStream(
        private val bytes: ByteArray,
        private val limit: Int,
    ) : InputStream() {
        private var read = 0

        private fun guard() {
            if (read >= limit) throw IOException("read past the streaming limit")
        }

        override fun read(): Int {
            guard()
            if (read >= bytes.size) return -1
            return bytes[read++].toInt() and 0xFF
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            guard()
            if (read >= bytes.size) return -1
            val count = minOf(length, limit - read, bytes.size - read)
            System.arraycopy(bytes, read, buffer, offset, count)
            read += count
            return count
        }
    }

    private fun catalogue(count: Int): String = buildString {
        append('[')
        for (index in 1..count) {
            if (index > 1) append(',')
            append('{')
            append("\"stream_id\":$index,")
            append("\"name\":\"Channel $index\",")
            append("\"stream_icon\":\"http://panel/logo/$index.png\",")
            append("\"category_id\":\"${index % 40}\",")
            append("\"num\":\"$index.0\",")
            append("\"tv_archive\":1,")
            append("\"tv_archive_duration\":7")
            append('}')
        }
        append(']')
    }

    @Test
    fun `one row is read without touching the rest of the catalogue`() {
        // 20,000 rows are megabytes; a single element must fit in a few KB.
        val bytes = catalogue(20_000).toByteArray(Charsets.UTF_8)
        val stream = GuardedStream(bytes, limit = 64 * 1024)

        val first = decodeStreams(json, stream, StreamKind.LIVE).take(1).toList()

        assertEquals(1, first.size)
        assertEquals("1", first.first().id)
        assertEquals("Channel 1", first.first().name)
    }

    @Test
    fun `the whole stream is read when the sequence is consumed`() {
        val streams = decodeStreams(
            json,
            catalogue(15_000).byteInputStream(),
            StreamKind.LIVE,
        ).toList()

        assertEquals(15_000, streams.size)
        // The defensive readers still see numbers as strings and "7.0" as 7.
        assertEquals(1, streams.first().channelNumber)
        assertTrue(streams.first().supportsArchive)
        assertEquals(7, streams.first().archiveDays)
    }

    @Test
    fun `a row without an id or a name is skipped, not fatal`() {
        val payload = """
            [
              {"stream_id":1,"name":"Good"},
              {"name":"No id"},
              {"stream_id":2},
              {"series_id":9,"name":"Series by another key"}
            ]
        """.trimIndent()
        val streams = decodeStreams(
            json,
            payload.byteInputStream(),
            StreamKind.SERIES,
        ).toList()
        assertEquals(listOf("1", "9"), streams.map { it.id })
    }
}
