package com.iptvplayer.core.player.timeshift

import java.io.BufferedOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * A loopback HTTP server for the RAM ring.
 *
 * The player can read a file or an HTTP URL, never a `ByteArray`, so a ring kept
 * in memory has to be served. It listens only on 127.0.0.1 and answers two
 * routes: the playlist and the segments by name.
 */
class TimeshiftServer(private val ring: TimeshiftRing) {
    private val segments = ConcurrentHashMap<String, ByteArray>()
    private var socket: ServerSocket? = null
    private var port = 0

    fun start() {
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        socket = server
        port = server.localPort
        thread(isDaemon = true, name = "timeshift-http") {
            while (!server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { serve(client) }
            }
        }
    }

    fun stop() {
        runCatching { socket?.close() }
        socket = null
        segments.clear()
    }

    fun put(name: String, bytes: ByteArray) {
        val alive = ring.all().mapTo(HashSet()) { it.name }
        segments.keys.retainAll(alive)
        if (name in alive) segments[name] = bytes
    }

    fun playlistUrl(): String = "http://127.0.0.1:$port/index.m3u8"

    private fun serve(client: Socket) {
        client.use { connection ->
            val input = connection.getInputStream().bufferedReader()
            val requestLine = input.readLine().orEmpty()
            // Drain the headers; the server ignores them.
            while (true) {
                val line = input.readLine() ?: break
                if (line.isEmpty()) break
            }
            val path = requestLine.split(' ').getOrNull(1)?.substringBefore('?')?.trimStart('/').orEmpty()
            val body: ByteArray? = when {
                path == "index.m3u8" -> if (ring.size > 0) ring.playlist().toByteArray() else null
                path.startsWith("seg_") -> segments[path]
                else -> null
            }
            val out = BufferedOutputStream(connection.getOutputStream())
            if (body == null) {
                out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            } else {
                val type = if (path.endsWith(".m3u8")) "application/vnd.apple.mpegurl" else "video/mp2t"
                out.write(
                    ("HTTP/1.1 200 OK\r\nContent-Type: $type\r\n" +
                        "Content-Length: ${body.size}\r\nCache-Control: no-store\r\n" +
                        "Connection: close\r\n\r\n").toByteArray(),
                )
                out.write(body)
            }
            out.flush()
        }
    }
}
