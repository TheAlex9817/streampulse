package com.iptvplayer.core.player.timeshift

import com.iptvplayer.core.common.bestEffort
import java.io.BufferedOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * The loopback end of the proxy: the player reads *this*, never the provider.
 *
 * Two routes, `/index.m3u8` and `/seg_N.ts`. The playlist is generated from the
 * ring on every request, so a viewer who rewinds sees a window that keeps
 * sliding. While the upstream has not produced a segment yet the request waits —
 * zapping should look like a slow start, not like a failure — and if the upstream
 * refused outright the player is redirected to the real stream, which is the one
 * live connection this app is allowed.
 */
class TimeshiftServer(
    private val ring: TimeshiftRing,
    private val store: SegmentStore,
    private val upstreamUrl: String,
    private val firstSegmentWaitMs: Long = 6_000L,
    /** Shared with the proxy: it writes the state, the server reads it. */
    val window: LiveWindowMachine = LiveWindowMachine(),
    /** Only names the loopback threads; every session owns its own server. */
    private val sessionId: String = "session",
) {
    private var socket: ServerSocket? = null
    private var port = 0

    /**
     * Whether this session already handed the player a playlist. The first one
     * waits for a movable window; later reloads serve whatever is left, because
     * a budget squeeze must not turn a playing channel into an error.
     */
    @Volatile
    private var served = false

    fun start() {
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        socket = server
        port = server.localPort
        thread(isDaemon = true, name = "timeshift-proxy-$sessionId") {
            while (!server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true, name = "timeshift-request-$sessionId") {
                    try {
                        serve(client)
                    } catch (_: IOException) {
                        // The player zapped away or aborted the response mid-segment:
                        // a broken per-client connection must stay in its own thread.
                    }
                }
            }
        }
    }

    fun stop() {
        bestEffort { socket?.close() }
        socket = null
    }

    fun playlistUrl(): String = "http://127.0.0.1:$port/index.m3u8"

    private fun serve(client: Socket) {
        client.use { connection ->
            val input = connection.getInputStream().bufferedReader()
            val requestLine = input.readLine().orEmpty()
            val headers = HashMap<String, String>(8)
            while (true) {
                val line = input.readLine() ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] =
                        line.substring(colon + 1).trim()
                }
            }
            val path = requestLine.split(' ').getOrNull(1)?.substringBefore('?')?.trimStart('/').orEmpty()
            val out = BufferedOutputStream(connection.getOutputStream())
            when {
                path == "index.m3u8" -> servePlaylist(out)
                path.startsWith("seg_") -> serveSegment(out, path, headers["range"])
                else -> notFound(out)
            }
            out.flush()
        }
    }

    private fun servePlaylist(out: BufferedOutputStream) {
        // Wait for the first segment, not for a "movable" window: on a slow
        // channel three 512 KB segments are twelve seconds, and the player sat
        // on a spinner (or a 503 retry) while the window was perfectly usable.
        // A live playlist may grow from one segment; the player reloads it.
        val deadline = System.currentTimeMillis() + firstSegmentWaitMs
        while (!served && ring.size == 0 && !window.isClosed && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
        }
        if (ring.size == 0) {
            // Nothing to serve. A closed window can never grow: hand the player
            // the real stream rather than a 503, which it retries with backoff
            // before answering with the whole attempt ladder. While the window
            // is still connecting a segment may yet arrive, so the request
            // keeps the slow-start answer: redirecting now would open a second
            // provider connection behind the proxy's back.
            if (window.isClosed) {
                out.write(
                    ("HTTP/1.1 302 Found\r\nLocation: $upstreamUrl\r\n" +
                        "Content-Length: 0\r\nConnection: close\r\n\r\n").toByteArray(),
                )
            } else {
                out.write("HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\n\r\n".toByteArray())
            }
            return
        }
        served = true
        // The upstream ended: close the window so the player drains it and stops
        // at the edge. A live window that never grows is a spinner forever.
        val body = ring.playlist(closed = window.isClosed).toByteArray()
        head(out, body.size, "application/vnd.apple.mpegurl")
        out.write(body)
    }

    private fun serveSegment(out: BufferedOutputStream, path: String, range: String?) {
        val body = store.get(path)
        if (body == null) {
            notFound(out)
            return
        }
        val start = rangeStart(range) ?: 0L
        if (start >= body.size) {
            // Beyond the segment: the player asked for bytes that are not here.
            out.write(
                ("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */${body.size}\r\n" +
                    "Content-Length: 0\r\nConnection: close\r\n\r\n").toByteArray(),
            )
            return
        }
        if (start == 0L) {
            head(out, body.size, "video/mp2t")
            out.write(body)
            return
        }
        val slice = body.copyOfRange(start.toInt(), body.size)
        out.write(
            ("HTTP/1.1 206 Partial Content\r\nContent-Type: video/mp2t\r\n" +
                "Content-Range: bytes ${start}-${body.size - 1}/${body.size}\r\n" +
                "Content-Length: ${slice.size}\r\nAccept-Ranges: bytes\r\n" +
                "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(),
        )
        out.write(slice)
    }

    private fun head(out: BufferedOutputStream, length: Int, type: String) {
        out.write(
            ("HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: $length\r\n" +
                "Accept-Ranges: bytes\r\n" +
                "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(),
        )
    }

    private fun notFound(out: BufferedOutputStream) {
        out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray())
    }
}

/**
 * The first byte a player asked for, from a `Range: bytes=N-` header.
 *
 * Only the "from N to the end" shape is honoured: it is the only one a media
 * player sends for a segment it is resuming, and answering the wrong range is
 * worse than ignoring the header.
 */
internal fun rangeStart(header: String?): Long? {
    val value = header?.trim() ?: return null
    if (!value.startsWith("bytes=", ignoreCase = true)) return null
    val spec = value.substringAfter('=').substringBefore(',')
    val start = spec.substringBefore('-').trim()
    if (start.isEmpty()) return null
    return start.toLongOrNull()?.takeIf { it >= 0 }
}
