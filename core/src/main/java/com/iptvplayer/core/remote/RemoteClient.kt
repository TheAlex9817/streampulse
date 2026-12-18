package com.iptvplayer.core.remote

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The controller half: a couple of calls with a short timeout.
 *
 * Every failure is "no answer" (null/false): the remote screen shows the device
 * as unreachable and the user can retry, instead of the app dying on a device
 * that went to sleep.
 */
class RemoteClient(private val pin: String) {

    suspend fun state(baseUrl: String): RemoteState? = withContext(Dispatchers.IO) {
        val (code, body) = call(baseUrl.trimEnd('/') + RemoteProtocol.PATH_STATE, "GET", null)
        if (code != 200) null else RemoteProtocol.decodeState(body)
    }

    /**
     * The target's answer, or null when it did not answer at all.
     *
     * "No answer" and "answered no" are different failures: the first is a device
     * that went away, the second is a device that understood and refused. A 400
     * is an answer (a command this peer does not know), so its reply is read;
     * 401/429 are not.
     */
    suspend fun send(baseUrl: String, command: RemoteCommand): RemoteReply? = withContext(Dispatchers.IO) {
        val (code, body) = call(
            baseUrl.trimEnd('/') + RemoteProtocol.PATH_COMMAND,
            "POST",
            RemoteProtocol.commandBody(command),
        )
        if (code == 200 || code == 400) RemoteProtocol.decodeReply(body) else null
    }

    private fun call(url: String, method: String, body: String?): Pair<Int, String> {
        val connection = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull()
            ?: return -1 to ""
        return try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.requestMethod = method
            connection.setRequestProperty(RemoteProtocol.HEADER_PIN, pin)
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = runCatching { connection.responseCode }.getOrDefault(-1)
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            code to (stream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "")
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 2_000
    }
}
