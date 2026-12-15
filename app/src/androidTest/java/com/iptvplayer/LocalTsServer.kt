package com.iptvplayer

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import kotlin.concurrent.thread

/**
 * Minimal HTTP upstream that serves one MPEG-TS file to the proxy or player.
 *
 * By default it binds loopback and closes after one body, which is what the
 * timeshift fixture tests want. Passing a LAN [host] lets the cast-source test
 * use a genuinely non-loopback upstream; [continuous] keeps the connection open
 * and replays the body so a live player does not reach the end of the fixture
 * while a background/remote test is still exercising it.
 */
class LocalTsServer(
    private val body: ByteArray,
    private val host: String = "127.0.0.1",
    private val continuous: Boolean = false,
) {

    private val socket = ServerSocket(0, 16, InetAddress.getByName(host))
    private val clients: MutableSet<Socket> = Collections.synchronizedSet(HashSet())

    val port: Int get() = socket.localPort

    fun url(path: String = "/live.ts"): String = "http://$host:$port$path"

    @Volatile
    private var running = true

    fun start() {
        thread(isDaemon = true, name = "local-ts-accept") {
            while (running && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                clients.add(client)
                thread(isDaemon = true, name = "local-ts-serve") { serve(client) }
            }
        }
    }

    fun stop() {
        running = false
        runCatching { socket.close() }
        val open = synchronized(clients) { clients.toList() }
        open.forEach { runCatching { it.close() } }
        clients.clear()
    }

    private fun serve(client: Socket) {
        runCatching {
            client.use { connection ->
                val input = connection.getInputStream().bufferedReader()
                val requestLine = input.readLine().orEmpty()
                while (true) {
                    val line = input.readLine() ?: break
                    if (line.isEmpty()) break
                }
                if (!requestLine.startsWith("GET ")) {
                    connection.getOutputStream().write(
                        "HTTP/1.1 405 Method Not Allowed\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .toByteArray(),
                    )
                    return
                }
                val out = connection.getOutputStream()
                if (continuous) {
                    out.write(
                        ("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\n" +
                            "Connection: close\r\n\r\n").toByteArray(),
                    )
                    out.flush()
                    while (running && !connection.isClosed) {
                        out.write(body)
                        out.flush()
                        // Backpressure and a small pause keep the replay from
                        // spinning a CPU as fast as the socket accepts bytes.
                        runCatching { Thread.sleep(20) }
                    }
                } else {
                    out.write(
                        ("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\n" +
                            "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray(),
                    )
                    out.write(body)
                    out.flush()
                }
            }
        }
        clients.remove(client)
    }
}
