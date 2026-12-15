package com.iptvplayer

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** Minimal loopback HTTP upstream that serves one MPEG-TS file to the proxy. */
class LocalTsServer(private val body: ByteArray) {

    private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))

    val port: Int get() = socket.localPort

    fun url(path: String = "/live.ts"): String = "http://127.0.0.1:$port$path"

    @Volatile
    private var running = true

    fun start() {
        thread(isDaemon = true, name = "local-ts-accept") {
            while (running && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                thread(isDaemon = true, name = "local-ts-serve") { serve(client) }
            }
        }
    }

    fun stop() {
        running = false
        runCatching { socket.close() }
    }

    private fun serve(client: Socket) {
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
            out.write(
                ("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\n" +
                    "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray(),
            )
            out.write(body)
            out.flush()
        }
    }
}
