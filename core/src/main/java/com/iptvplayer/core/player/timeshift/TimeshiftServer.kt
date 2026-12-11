package com.iptvplayer.core.player.timeshift

import com.iptvplayer.core.common.bestEffort
import java.io.BufferedOutputStream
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
) {
    private var socket: ServerSocket? = null
    private var port = 0

    @Volatile
    var upstreamFailed: Boolean = false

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
        thread(isDaemon = true, name = "timeshift-proxy") {
            while (!server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { serve(client) }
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
            while (true) {
                val line = input.readLine() ?: break
                if (line.isEmpty()) break
            }
            val path = requestLine.split(' ').getOrNull(1)?.substringBefore('?')?.trimStart('/').orEmpty()
            val out = BufferedOutputStream(connection.getOutputStream())
            when {
                path == "index.m3u8" -> servePlaylist(out)
                path.startsWith("seg_") -> serveSegment(out, path)
                else -> notFound(out)
            }
            out.flush()
        }
    }

    private fun servePlaylist(out: BufferedOutputStream) {
        val deadline = System.currentTimeMillis() + firstSegmentWaitMs
        while (!served && !ring.ready && !upstreamFailed && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
        }
        if (ring.size == 0) {
            // Nothing to serve: hand the player the real stream rather than a
            // broken window. One connection either way.
            if (upstreamFailed) {
                out.write(
                    ("HTTP/1.1 302 Found\r\nLocation: $upstreamUrl\r\n" +
                        "Content-Length: 0\r\nConnection: close\r\n\r\n").toByteArray(),
                )
            } else {
                out.write("HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\n\r\n".toByteArray())
            }
            return
        }
        if (!served && !ring.ready) {
            // A one-segment window opens a player it cannot move in; better to
            // make it retry than to serve a window that lies.
            out.write("HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\n\r\n".toByteArray())
            return
        }
        served = true
        // The upstream ended: close the window so the player drains it and stops
        // at the edge. A live window that never grows is a spinner forever.
        val body = ring.playlist(closed = upstreamFailed).toByteArray()
        head(out, body.size, "application/vnd.apple.mpegurl")
        out.write(body)
    }

    private fun serveSegment(out: BufferedOutputStream, path: String) {
        val body = store.get(path)
        if (body == null) {
            notFound(out)
            return
        }
        head(out, body.size, "video/mp2t")
        out.write(body)
    }

    private fun head(out: BufferedOutputStream, length: Int, type: String) {
        out.write(
            ("HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: $length\r\n" +
                "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(),
        )
    }

    private fun notFound(out: BufferedOutputStream) {
        out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray())
    }
}
