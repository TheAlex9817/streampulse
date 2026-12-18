package com.iptvplayer.core.remote

import com.iptvplayer.core.common.bestEffort
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * The target half: a small HTTP server that only answers on the LAN, only with
 * the PIN, and only while the feature is on.
 *
 * The PIN is four digits, so it is rate-limited per address: five wrong tries
 * pause that address for a minute. Without the pause, a laptop on the same
 * Wi-Fi would walk all ten thousand combinations in seconds.
 */
class RemoteServer(
    private val bindAddress: String,
    pin: String,
    private val target: RemoteTarget,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    private val pinBytes = pin.toByteArray()
    private val failures = ConcurrentHashMap<String, Attempts>()
    private var socket: ServerSocket? = null
    private var port = 0

    private class Attempts(var count: Int = 0, var blockedUntil: Long = 0L)

    /** Starts the server; null when the address cannot be bound. */
    fun start(): String? {
        stop()
        val server = runCatching {
            ServerSocket(0, 8, InetAddress.getByName(bindAddress))
        }.getOrNull() ?: return null
        socket = server
        port = server.localPort
        thread(isDaemon = true, name = "remote-control") {
            while (!server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { serve(client) }
            }
        }
        return "http://$bindAddress:$port"
    }

    fun stop() {
        bestEffort { socket?.close() }
        socket = null
        port = 0
    }

    fun baseUrl(): String? = if (port > 0) "http://$bindAddress:$port" else null

    /** The bound port, for the service record the peers discover. */
    fun port(): Int = port

    private fun serve(client: java.net.Socket) {
        client.use { connection ->
            val reader = BufferedReader(InputStreamReader(connection.getInputStream()))
            val requestLine = reader.readLine().orEmpty()
            val parts = requestLine.split(' ')
            val method = parts.getOrNull(0).orEmpty()
            val path = parts.getOrNull(1).orEmpty().substringBefore('?')

            var pin: String? = null
            var contentLength = 0
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon <= 0) continue
                val name = line.substring(0, colon).trim()
                val value = line.substring(colon + 1).trim()
                when {
                    name.equals(RemoteProtocol.HEADER_PIN, ignoreCase = true) -> pin = value
                    name.equals("Content-Length", ignoreCase = true) -> contentLength = value.toIntOrNull() ?: 0
                }
            }

            val out = java.io.BufferedOutputStream(connection.getOutputStream())
            val address = connection.inetAddress?.hostAddress.orEmpty()
            val rejection = authorise(address, pin)
            if (rejection != null) {
                respond(out, rejection.first, rejection.second)
                return
            }

            val body = if (contentLength > 0) {
                val buffer = CharArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    val n = reader.read(buffer, read, contentLength - read)
                    if (n < 0) break
                    read += n
                }
                String(buffer, 0, read)
            } else {
                ""
            }

            // A target that throws must not take the app down with it: the
            // process dies with any uncaught exception, so it is answered as a
            // failed command and the server stays up for the next one.
            val (status, payload) = runCatching {
                when {
                    method == "GET" && path == RemoteProtocol.PATH_STATE ->
                        200 to RemoteProtocol.stateBody(target.state())

                    method == "POST" && path == RemoteProtocol.PATH_COMMAND -> execute(body)

                    else -> 404 to RemoteProtocol.replyBody(RemoteReply(false, "unknown route"))
                }
            }.getOrElse { 500 to RemoteProtocol.replyBody(RemoteReply(false, "command failed")) }
            respond(out, status, payload)
            out.flush()
        }
    }

    /** Null when the request may go on; otherwise the status and body to answer. */
    private fun authorise(address: String, provided: String?): Pair<Int, String>? {
        val attempts = failures[address]
        if (attempts != null && attempts.blockedUntil > clock()) {
            return 429 to RemoteProtocol.replyBody(RemoteReply(false, "too many attempts"))
        }
        if (provided != null && MessageDigest.isEqual(pinBytes, provided.toByteArray())) {
            failures.remove(address)
            return null
        }
        val next = failures[address] ?: Attempts().also { failures[address] = it }
        next.count++
        if (next.count >= MAX_ATTEMPTS) {
            next.count = 0
            next.blockedUntil = clock() + BLOCK_MS
        }
        return 401 to RemoteProtocol.replyBody(RemoteReply(false, "wrong pin"))
    }

    private fun execute(body: String): Pair<Int, String> {
        val command = RemoteProtocol.decodeCommand(body)
            ?: return 400 to RemoteProtocol.replyBody(RemoteReply(false, "malformed command"))
        val ok = when (command.action) {
            RemoteActions.PLAY -> {
                val url = command.url?.takeIf { it.isNotBlank() }
                val name = command.name?.takeIf { it.isNotBlank() }
                if (url == null || name == null) {
                    return 400 to RemoteProtocol.replyBody(RemoteReply(false, "play needs url and name"))
                }
                target.play(url, name, command.kind ?: "LIVE")
            }

            RemoteActions.SEEK -> {
                val position = command.positionMs
                if (position == null || position < 0) {
                    return 400 to RemoteProtocol.replyBody(RemoteReply(false, "seek needs positionMs"))
                }
                target.control(command.action, position)
            }

            RemoteActions.PAUSE, RemoteActions.RESUME, RemoteActions.STOP,
            RemoteActions.NEXT, RemoteActions.PREVIOUS,
            -> target.control(command.action, null)

            RemoteActions.NAVIGATE -> {
                val destination = command.target
                if (destination == null || destination !in RemoteNavigation.ALL) {
                    return 400 to RemoteProtocol.replyBody(RemoteReply(false, "unknown destination"))
                }
                target.companion(command)
            }

            RemoteActions.SEARCH -> {
                val text = RemoteProtocol.cleanSearchText(command.text)
                    ?: return 400 to RemoteProtocol.replyBody(RemoteReply(false, "search needs text"))
                target.companion(command.copy(text = text))
            }

            RemoteActions.MULTIVIEW -> {
                val hasChannel = (command.streamId ?: 0L) > 0L || !command.name.isNullOrBlank()
                if (!hasChannel) {
                    return 400 to RemoteProtocol.replyBody(RemoteReply(false, "multiview needs a channel"))
                }
                target.companion(command)
            }

            else -> return 400 to RemoteProtocol.replyBody(RemoteReply(false, "unknown action"))
        }
        return 200 to RemoteProtocol.replyBody(RemoteReply(ok))
    }

    private fun respond(out: java.io.BufferedOutputStream, status: Int, body: String) {
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            429 -> "Too Many Requests"
            500 -> "Internal Server Error"
            else -> "Error"
        }
        val bytes = body.toByteArray()
        out.write(
            ("HTTP/1.1 $status $reason\r\nContent-Type: application/json; charset=utf-8\r\n" +
                "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(),
        )
        out.write(bytes)
        out.flush()
    }

    private companion object {
        const val MAX_ATTEMPTS = 5
        const val BLOCK_MS = 60_000L
    }
}
