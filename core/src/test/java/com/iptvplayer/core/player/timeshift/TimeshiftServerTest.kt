package com.iptvplayer.core.player.timeshift

import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The loopback end, over real sockets.
 *
 * The proxy is the only way the player reaches a live channel, so its contract
 * is worth a test: a playlist is served only when the window can actually be
 * moved in, and a segment named in a playlist can be fetched.
 */
class TimeshiftServerTest {

    private fun segment(n: Long) =
        TimeshiftSegment(sequence = n, name = "seg_$n.ts", bytes = 1_000, seconds = 1.0)

    private fun portOf(server: TimeshiftServer): String =
        server.playlistUrl().removePrefix("http://127.0.0.1:").substringBefore('/')

    private fun getBytes(url: String, range: String? = null): Triple<Int, Int, String?> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 2_000
        connection.readTimeout = 2_000
        if (range != null) connection.setRequestProperty("Range", range)
        return try {
            val code = connection.responseCode
            // A 4xx has no input stream; reading it throws instead of returning.
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val size = stream?.use { it.readBytes().size } ?: 0
            Triple(code, size, connection.getHeaderField("Content-Range"))
        } finally {
            connection.disconnect()
        }
    }

    private fun get(url: String): Pair<Int, String> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 2_000
        connection.readTimeout = 2_000
        return try {
            val code = connection.responseCode
            val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }
                .orEmpty()
            code to body
        } finally {
            connection.disconnect()
        }
    }

    /** Status without following a redirect, for claims about what is not answered. */
    private fun getNoRedirect(url: String): Pair<Int, String?> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 2_000
        connection.readTimeout = 2_000
        return try {
            connection.responseCode to connection.getHeaderField("Location")
        } finally {
            connection.disconnect()
        }
    }

    @Test
    fun `the playlist is served as soon as one segment exists`() {
        val ring = TimeshiftRing(budgetBytes = 10_000_000, segmentSeconds = 1.0)
        val store = MemorySegmentStore()
        val server = TimeshiftServer(ring, store, "http://upstream/live.ts", firstSegmentWaitMs = 100)
        server.start()
        try {
            // Waiting for a "movable" window cost twelve seconds on a slow
            // channel; a live playlist may grow from one segment.
            ring.add(segment(0))
            store.put("seg_0.ts", ByteArray(16))
            val (firstCode, firstBody) = get(server.playlistUrl())
            assertEquals(200, firstCode)
            assertTrue(firstBody.contains("seg_0.ts"))

            ring.add(segment(1))
            ring.add(segment(2))
            store.put("seg_1.ts", ByteArray(16))
            store.put("seg_2.ts", ByteArray(16))

            val (code, body) = get(server.playlistUrl())
            assertEquals(200, code)
            assertTrue(body.contains("#EXT-X-MEDIA-SEQUENCE:0"))
            assertTrue(body.contains("seg_2.ts"))

            val (segmentCode, segmentSize, _) = getBytes("http://127.0.0.1:${portOf(server)}/seg_2.ts")
            assertEquals(200, segmentCode)
            assertEquals(16, segmentSize)
        } finally {
            server.stop()
        }
    }

    @Test
    fun `a reload after the window shrinks still serves the channel`() {
        val ring = TimeshiftRing(budgetBytes = 3_000L, segmentSeconds = 1.0)
        val store = MemorySegmentStore()
        val server = TimeshiftServer(ring, store, "http://upstream/live.ts", firstSegmentWaitMs = 100)
        server.start()
        try {
            repeat(3) { n ->
                ring.add(segment(n.toLong()))
                store.put("seg_$n.ts", ByteArray(16))
            }
            assertEquals(200, get(server.playlistUrl()).first)

            // A tighter budget evicts down to two segments mid-session. The
            // player is already reading: an error here would stop the channel.
            ring.add(TimeshiftSegment(sequence = 3, name = "seg_3.ts", bytes = 3_000, seconds = 1.0))
            store.put("seg_3.ts", ByteArray(16))
            val (code, body) = get(server.playlistUrl())
            assertEquals(200, code)
            assertTrue(body.contains("seg_3.ts"))
        } finally {
            server.stop()
        }
    }

    @Test
    fun `an ended upstream closes the playlist instead of freezing the edge`() {
        val ring = TimeshiftRing(budgetBytes = 10_000_000, segmentSeconds = 1.0)
        val store = MemorySegmentStore()
        val server = TimeshiftServer(ring, store, "http://upstream/live.ts", firstSegmentWaitMs = 100)
        server.start()
        try {
            repeat(3) { n ->
                ring.add(segment(n.toLong()))
                store.put("seg_$n.ts", ByteArray(16))
            }
            assertEquals(200, get(server.playlistUrl()).first)

            // The provider closed the stream: the window drains and stops at the
            // edge, instead of a live playlist that never grows.
            server.window.onUpstreamClosed()
            val (code, body) = get(server.playlistUrl())
            assertEquals(200, code)
            assertTrue(body.contains("#EXT-X-ENDLIST"))
        } finally {
            server.stop()
        }
    }

    @Test
    fun `an ended upstream with nothing in the ring redirects instead of answering 503`() {
        val ring = TimeshiftRing(budgetBytes = 10_000_000, segmentSeconds = 1.0)
        val server = TimeshiftServer(
            ring,
            MemorySegmentStore(),
            "http://upstream/live.ts",
            firstSegmentWaitMs = 100,
        )
        server.start()
        try {
            // The provider closed before publishing anything: no segment can
            // ever arrive. Media3 retries a 503 with backoff and the player
            // then walks the attempt ladder, so this dead window would cost
            // every source instead of one direct attempt.
            server.window.onUpstreamClosed()
            val connection = URL(server.playlistUrl()).openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 2_000
            connection.readTimeout = 2_000
            try {
                assertEquals(302, connection.responseCode)
                assertEquals("http://upstream/live.ts", connection.getHeaderField("Location"))
            } finally {
                connection.disconnect()
            }
        } finally {
            server.stop()
        }
    }

    @Test
    fun `a connecting window keeps the slow start answer instead of redirecting`() {
        val ring = TimeshiftRing(budgetBytes = 10_000_000, segmentSeconds = 1.0)
        val server = TimeshiftServer(
            ring,
            MemorySegmentStore(),
            "http://upstream/live.ts",
            firstSegmentWaitMs = 100,
        )
        server.start()
        try {
            // No segment yet, but the window can still grow: the request waits
            // and then reports "not ready" instead of opening a second
            // upstream connection the provider may not allow.
            assertEquals(503, getNoRedirect(server.playlistUrl()).first)
        } finally {
            server.stop()
        }
    }

    @Test
    fun `a segment evicted from ring and store is a 404 after its grace`() {
        val ring = TimeshiftRing(budgetBytes = 3_000L, segmentSeconds = 1.0)
        val store = MemorySegmentStore()
        val server = TimeshiftServer(ring, store, "http://upstream/live.ts", firstSegmentWaitMs = 100)
        server.start()
        try {
            repeat(4) { n ->
                ring.add(segment(n.toLong()))
                store.put("seg_$n.ts", ByteArray(16))
            }
            // The tight budget evicted seg_0, and its 10 s grace is over: the
            // file is gone while a playlist a slow client still holds names it.
            store.remove("seg_0.ts")
            assertEquals(404, getBytes("http://127.0.0.1:${portOf(server)}/seg_0.ts").first)
        } finally {
            server.stop()
        }
    }

    @Test
    fun `a range request resumes the segment instead of restarting it`() {
        val ring = TimeshiftRing(budgetBytes = 10_000_000, segmentSeconds = 1.0)
        val store = MemorySegmentStore()
        val server = TimeshiftServer(ring, store, "http://upstream/live.ts", firstSegmentWaitMs = 100)
        server.start()
        try {
            repeat(3) { n ->
                ring.add(segment(n.toLong()))
                store.put("seg_$n.ts", ByteArray(16) { it.toByte() })
            }
            val url = "http://127.0.0.1:${portOf(server)}/seg_2.ts"

            val (code, size, contentRange) = getBytes(url, range = "bytes=4-")
            assertEquals(206, code)
            assertEquals(12, size)
            assertEquals("bytes 4-15/16", contentRange)

            // Past the end: the player asked for bytes that are not there.
            assertEquals(416, getBytes(url, range = "bytes=99-").first)
        } finally {
            server.stop()
        }
    }

    @Test
    fun `a refused upstream hands the player the real address`() {
        val ring = TimeshiftRing(budgetBytes = 10_000_000, segmentSeconds = 1.0)
        val server = TimeshiftServer(ring, MemorySegmentStore(), "http://upstream/live.ts", 100)
        server.start()
        try {
            // Nothing was published and the call failed: the player must be sent
            // to the provider itself, the one live connection the app may hold.
            server.window.onUpstreamFailed()
            val connection = java.net.URL(server.playlistUrl()).openConnection()
                as java.net.HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 2_000
            connection.readTimeout = 2_000
            try {
                assertEquals(302, connection.responseCode)
                assertEquals("http://upstream/live.ts", connection.getHeaderField("Location"))
            } finally {
                connection.disconnect()
            }
        } finally {
            server.stop()
        }
    }

    @Test
    fun `a client aborting mid-segment does not escape its request thread`() {
        val ring = TimeshiftRing(budgetBytes = 10_000_000, segmentSeconds = 1.0)
        val store = MemorySegmentStore()
        val server = TimeshiftServer(ring, store, "http://upstream/live.ts", firstSegmentWaitMs = 100)
        val failures = Collections.synchronizedList(mutableListOf<Throwable>())
        val crashed = CountDownLatch(1)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            if (thread.name.startsWith("timeshift-")) {
                failures.add(error)
                crashed.countDown()
            } else {
                previous?.uncaughtException(thread, error)
            }
        }
        server.start()
        try {
            ring.add(segment(0))
            ring.add(segment(1))
            // Big enough that the server is still writing when the player zaps away.
            store.put("seg_0.ts", ByteArray(8 * 1024 * 1024) { 1 })
            store.put("seg_1.ts", ByteArray(16) { it.toByte() })
            val port = portOf(server).toInt()

            Socket("127.0.0.1", port).use { client ->
                client.setSoLinger(true, 0)
                val output = client.getOutputStream()
                output.write("GET /seg_0.ts HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray())
                output.flush()
                val input = client.getInputStream()
                val header = StringBuilder()
                while (!header.endsWith("\r\n\r\n")) {
                    val byte = input.read()
                    if (byte < 0) break
                    header.append(byte.toChar())
                }
            }

            // The next player on the same server is still served.
            val (code, size, _) = getBytes("http://127.0.0.1:$port/seg_1.ts")
            assertEquals(200, code)
            assertEquals(16, size)
            assertFalse("uncaught on timeshift thread: $failures", crashed.await(1, TimeUnit.SECONDS))
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
            server.stop()
        }
    }

    @Test
    fun `an unknown path is a 404`() {
        val ring = TimeshiftRing(budgetBytes = 10_000_000, segmentSeconds = 1.0)
        val server = TimeshiftServer(ring, MemorySegmentStore(), "http://upstream/live.ts")
        server.start()
        try {
            assertEquals(404, get("http://127.0.0.1:${portOf(server)}/nope").first)
        } finally {
            server.stop()
        }
    }
}
