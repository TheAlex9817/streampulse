package com.iptvplayer.feature.playlists

import com.iptvplayer.core.common.bestEffort
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.Collections
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** The fields a phone sends to the TV. */
data class RemotePlaylist(
    val name: String,
    val url: String,
    val username: String,
    val password: String,
    val epgUrl: String,
    val userAgent: String,
)

/**
 * Tiny one-shot HTTP server for the phone-to-TV handoff.
 *
 * Typing a long Xtream URL with a remote is miserable, so the TV shows a QR
 * with a LAN URL; the phone opens a small form, submits it, and the TV fills
 * the add-playlist fields. The server binds only while the screen is open,
 * uses an unguessable path token, caps the body size and dies after one POST
 * (or five minutes).
 */
@Singleton
class QrImportServer @Inject constructor() {

    private var session: Session? = null

    fun start(onReceived: (RemotePlaylist) -> Unit): Session? {
        stop()
        val ip = localIpv4() ?: return null
        val server = runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getByName(ip), 0), 4)
            }
        }.getOrElse {
            // Some TV network stacks refuse to bind to the interface address:
            // fall back to all interfaces and keep the LAN IP in the URL.
            runCatching { ServerSocket(0) }.getOrNull() ?: return null
        }
        val token = randomToken()
        val url = "http://$ip:${server.localPort}/$token"
        val created = Session(url, server)
        created.thread = Thread({ serve(created, token, onReceived) }, "qr-import").apply {
            isDaemon = true
            start()
        }
        session = created
        return created
    }

    fun stop() {
        session?.close()
        session = null
    }

    private fun serve(session: Session, token: String, onReceived: (RemotePlaylist) -> Unit) {
        session.server.soTimeout = SOCKET_TIMEOUT_MS
        val deadline = System.currentTimeMillis() + SESSION_MS
        try {
            while (!session.closed && System.currentTimeMillis() < deadline) {
                val socket = try {
                    session.server.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: IOException) {
                    break
                }
                socket.use { handle(it, token, onReceived, session) }
                if (session.received) break
            }
        } finally {
            session.close()
        }
    }

    private fun handle(
        socket: java.net.Socket,
        token: String,
        onReceived: (RemotePlaylist) -> Unit,
        session: Session,
    ) {
        socket.soTimeout = SOCKET_TIMEOUT_MS
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
        val requestLine = reader.readLine() ?: return
        val parts = requestLine.split(' ')
        if (parts.size < 2) return
        val method = parts[0].uppercase(Locale.ROOT)
        val path = parts[1]

        var contentLength = 0
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            val separator = line.indexOf(':')
            if (separator > 0) {
                val header = line.substring(0, separator).trim()
                val value = line.substring(separator + 1).trim()
                if (header.equals("Content-Length", ignoreCase = true)) {
                    contentLength = value.toIntOrNull() ?: 0
                }
            }
        }

        if (path != "/$token") {
            respond(socket, 404, "Not found", "<h1>Not found</h1>")
            return
        }

        when (method) {
            "GET" -> respond(socket, 200, "OK", formHtml(token))
            "POST" -> {
                if (contentLength <= 0 || contentLength > MAX_BODY_BYTES) {
                    respond(socket, 400, "Bad request", "<h1>Bad request</h1>")
                    return
                }
                val body = CharArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    val count = reader.read(body, read, contentLength - read)
                    if (count < 0) break
                    read += count
                }
                val fields = parseForm(String(body, 0, read))
                val url = fields["url"].orEmpty().trim()
                if (url.isEmpty()) {
                    respond(socket, 400, "Bad request", "<h1>The URL is required</h1>")
                    return
                }
                val playlist = RemotePlaylist(
                    name = fields["name"].orEmpty().trim(),
                    url = url,
                    username = fields["username"].orEmpty().trim(),
                    password = fields["password"].orEmpty(),
                    epgUrl = fields["epg"].orEmpty().trim(),
                    userAgent = fields["ua"].orEmpty().trim(),
                )
                session.received = true
                onReceived(playlist)
                respond(
                    socket,
                    200,
                    "OK",
                    "<!doctype html><meta name='viewport' content='width=device-width,initial-scale=1'>" +
                        "<body style='font-family:system-ui;background:#0b0d12;color:#fff;padding:32px'>" +
                        "<h1>Received</h1><p>The TV is adding the playlist now. You can close this page.</p></body>",
                )
            }
            else -> respond(socket, 405, "Method not allowed", "<h1>Method not allowed</h1>")
        }
    }

    private fun respond(
        socket: java.net.Socket,
        code: Int,
        reason: String,
        html: String,
    ) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }.toByteArray(Charsets.UTF_8)
        bestEffort {
            socket.getOutputStream().use { output ->
                output.write(header)
                output.write(bytes)
                output.flush()
            }
        }
    }

    private fun formHtml(token: String): String = """
        <!doctype html>
        <html lang="en">
        <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <title>Send playlist to TV</title>
        <style>
          :root { color-scheme: dark; }
          body { margin:0; background:#0b0d12; color:#f2f5fa; font:16px/1.45 system-ui,-apple-system,Segoe UI,Roboto,sans-serif; }
          main { max-width:520px; margin:0 auto; padding:24px 18px 48px; }
          h1 { font-size:1.4rem; margin:8px 0 4px; }
          p { color:#9aa4b2; margin:0 0 20px; }
          label { display:block; margin:14px 0 6px; color:#c7ceda; font-size:.9rem; }
          input { width:100%; box-sizing:border-box; padding:12px 14px; border-radius:10px; border:1px solid #2b3340; background:#121722; color:#fff; font-size:1rem; }
          input:focus { outline:none; border-color:#0a84ff; }
          button { width:100%; margin-top:24px; padding:14px; border:0; border-radius:12px; background:#0a84ff; color:#fff; font-size:1rem; font-weight:600; }
          .hint { font-size:.82rem; color:#6f7a8a; margin-top:18px; }
        </style>
        </head>
        <body>
        <main>
          <h1>Send playlist to TV</h1>
          <p>Paste the link your provider gave you. The TV must be on the same Wi-Fi or Ethernet.</p>
          <form method="post" action="/$token">
            <label for="url">Playlist or Xtream URL</label>
            <input id="url" name="url" type="url" required autocapitalize="off" autocorrect="off" placeholder="http://provider.example/get.php?username=...">
            <label for="name">Name (optional)</label>
            <input id="name" name="name" autocapitalize="words" placeholder="My provider">
            <label for="username">Username (Xtream, optional)</label>
            <input id="username" name="username" autocapitalize="off" autocorrect="off">
            <label for="password">Password (Xtream, optional)</label>
            <input id="password" name="password" type="password">
            <label for="epg">EPG URL (optional)</label>
            <input id="epg" name="epg" type="url" autocapitalize="off" autocorrect="off">
            <label for="ua">User-Agent (optional)</label>
            <input id="ua" name="ua" autocapitalize="off" autocorrect="off">
            <button type="submit">Send to TV</button>
          </form>
          <p class="hint">This page only exists while the add-playlist screen is open on the TV.</p>
        </main>
        </body>
        </html>
    """.trimIndent()

    private fun parseForm(body: String): Map<String, String> =
        body.split('&').mapNotNull { pair ->
            val index = pair.indexOf('=')
            if (index <= 0) return@mapNotNull null
            val key = decode(pair.substring(0, index))
            val value = decode(pair.substring(index + 1))
            key to value
        }.toMap()

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    private fun randomToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun localIpv4(): String? = runCatching {
        Collections.list(NetworkInterface.getNetworkInterfaces())
            .filter { it.isUp && !it.isLoopback }
            // A VPN (tun/ppp) or the mobile stack would hand the phone an
            // address it cannot reach; prefer the real LAN interfaces.
            .filterNot { it.name.startsWith("tun") || it.name.startsWith("ppp") || it.name.startsWith("rmnet") }
            .sortedByDescending { it.name.startsWith("wlan") || it.name.startsWith("eth") }
            .flatMap { Collections.list(it.inetAddresses) }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress && !it.isLoopbackAddress }
            ?.hostAddress
    }.getOrNull()

    class Session internal constructor(
        val url: String,
        internal val server: ServerSocket,
    ) {
        @Volatile
        internal var closed = false

        @Volatile
        internal var received = false

        internal var thread: Thread? = null

        fun close() {
            closed = true
            bestEffort { server.close() }
        }
    }

    private companion object {
        const val SOCKET_TIMEOUT_MS = 30_000
        const val SESSION_MS = 5 * 60_000L
        const val MAX_BODY_BYTES = 64 * 1024
    }
}
