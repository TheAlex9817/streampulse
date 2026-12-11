package com.iptvplayer.core.sync

import com.iptvplayer.core.common.bestEffort
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.URL
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One-shot LAN transfer of this device's backup to another device.
 *
 * Same shape as the phone-to-TV QR server: bind while the screen is open, an
 * unguessable path token, one request, then die (or a two-minute timeout). The
 * payload is whatever the caller builds - a plain or encrypted backup - so the
 * receiving side reuses the normal restore path.
 */
@Singleton
class LanSyncServer @Inject constructor() {

    private var server: ServerSocket? = null

    @Volatile
    private var running = false

    /** Serves [payload] once and returns the URL to open on the other device. */
    fun start(payload: () -> String): String? {
        stop()
        val ip = LanAddress.localIpv4() ?: return null
        val socket = runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getByName(ip), 0), 4)
            }
        }.getOrElse {
            // Some TV network stacks refuse to bind to the interface address.
            runCatching { ServerSocket(0) }.getOrNull() ?: return null
        }
        val token = randomToken()
        val url = "http://$ip:${socket.localPort}/$token"
        server = socket
        running = true
        Thread({
            try {
                socket.soTimeout = TIMEOUT_MS
                socket.accept().use { client ->
                    val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                    val requestLine = reader.readLine().orEmpty()
                    // Consume the headers so the client sees a proper response.
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val body = if (requestLine.contains("/$token")) {
                        payload().toByteArray(Charsets.UTF_8)
                    } else {
                        ByteArray(0)
                    }
                    val status = if (body.isNotEmpty()) "200 OK" else "404 Not Found"
                    val out = client.getOutputStream()
                    out.write(
                        ("HTTP/1.1 $status\r\n" +
                            "Content-Type: application/json; charset=utf-8\r\n" +
                            "Content-Length: ${body.size}\r\n" +
                            "Connection: close\r\n\r\n").toByteArray(Charsets.US_ASCII),
                    )
                    out.write(body)
                    out.flush()
                }
            } catch (_: Exception) {
                // A timeout or a closed socket is the normal end of a one-shot.
            } finally {
                running = false
                bestEffort { socket.close() }
            }
        }, "lan-sync").apply {
            isDaemon = true
            start()
        }
        return url
    }

    fun stop() {
        running = false
        bestEffort { server?.close() }
        server = null
    }

    private fun randomToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private companion object {
        const val TIMEOUT_MS = 120_000
    }
}

/** The other half: fetch the payload the hosting device is serving. */
object LanSyncClient {

    suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
        val connection = URL(url.trim()).openConnection() as HttpURLConnection
        connection.connectTimeout = 5_000
        connection.readTimeout = 60_000
        try {
            connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            connection.disconnect()
        }
    }
}
