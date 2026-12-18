package com.iptvplayer.core.remote

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test

/**
 * The target half over real sockets: the PIN, the commands and the rate limit.
 */
class RemoteServerTest {

    private val played = ArrayList<Triple<String, String, String>>()
    private val controlled = ArrayList<Pair<String, Long?>>()
    private val companion = ArrayList<RemoteCommand>()
    private var playing = true

    private val target = object : RemoteTarget {
        override fun state() = RemoteState(
            device = "Salón",
            title = "LaLiga",
            playing = playing,
            positionMs = 1234,
        )

        override fun play(url: String, name: String, kind: String): Boolean {
            played += Triple(url, name, kind)
            return true
        }

        override fun control(action: String, positionMs: Long?): Boolean {
            controlled += action to positionMs
            return when (action) {
                RemoteActions.PAUSE -> { playing = false; true }
                RemoteActions.RESUME -> { playing = true; true }
                else -> true
            }
        }

        override fun companion(command: RemoteCommand): Boolean {
            companion += command
            return true
        }
    }

    private var server: RemoteServer? = null

    @After
    fun tearDown() {
        server?.stop()
    }

    private fun start(pin: String = "1234", clock: () -> Long = System::currentTimeMillis): String {
        val started = RemoteServer("127.0.0.1", pin, target, clock).also { server = it }
        val url = started.start()
        assumeNotNull(url)
        return url!!
    }

    private fun request(
        url: String,
        path: String,
        method: String = "GET",
        pin: String? = "1234",
        body: String? = null,
    ): Pair<Int, String> {
        val connection = URL(url + path).openConnection() as HttpURLConnection
        connection.connectTimeout = 2_000
        connection.readTimeout = 3_000
        connection.requestMethod = method
        if (pin != null) connection.setRequestProperty(RemoteProtocol.HEADER_PIN, pin)
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toByteArray()) }
        }
        return try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            code to (stream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "")
        } finally {
            connection.disconnect()
        }
    }

    @Test
    fun `the state needs the pin and then reports what plays`() {
        val url = start()
        assertEquals(401, request(url, RemoteProtocol.PATH_STATE, pin = null).first)
        assertEquals(401, request(url, RemoteProtocol.PATH_STATE, pin = "9999").first)

        val (code, body) = request(url, RemoteProtocol.PATH_STATE)
        assertEquals(200, code)
        assertEquals("Salón", RemoteProtocol.decodeState(body)?.device)
        assertTrue(RemoteProtocol.decodeState(body)?.playing == true)
    }

    @Test
    fun `play carries the url and the name to the target`() {
        val url = start()
        val (code, _) = request(
            url,
            RemoteProtocol.PATH_COMMAND,
            method = "POST",
            body = RemoteProtocol.commandBody(
                RemoteCommand(RemoteActions.PLAY, url = "http://panel/1.ts", name = "News", kind = "LIVE"),
            ),
        )
        assertEquals(200, code)
        assertEquals(Triple("http://panel/1.ts", "News", "LIVE"), played.single())
    }

    @Test
    fun `pause and seek reach the player`() {
        val url = start()
        request(
            url,
            RemoteProtocol.PATH_COMMAND,
            method = "POST",
            body = RemoteProtocol.commandBody(RemoteCommand(RemoteActions.PAUSE)),
        )
        request(
            url,
            RemoteProtocol.PATH_COMMAND,
            method = "POST",
            body = RemoteProtocol.commandBody(RemoteCommand(RemoteActions.SEEK, positionMs = 90_000)),
        )
        assertEquals(listOf(RemoteActions.PAUSE to null, RemoteActions.SEEK to 90_000L), controlled)
    }

    @Test
    fun `malformed and unknown commands are refused`() {
        val url = start()
        assertEquals(400, request(url, RemoteProtocol.PATH_COMMAND, method = "POST", body = "nope").first)
        assertEquals(
            400,
            request(
                url,
                RemoteProtocol.PATH_COMMAND,
                method = "POST",
                body = RemoteProtocol.commandBody(RemoteCommand("explode")),
            ).first,
        )
        assertEquals(
            400,
            request(
                url,
                RemoteProtocol.PATH_COMMAND,
                method = "POST",
                body = RemoteProtocol.commandBody(RemoteCommand(RemoteActions.PLAY, name = "No url")),
            ).first,
        )
    }

    @Test
    fun `five wrong pins pause the address`() {
        var now = 1_000L
        val url = start(clock = { now })
        repeat(5) { assertEquals(401, request(url, RemoteProtocol.PATH_STATE, pin = "0000").first) }

        // Even the right PIN waits out the pause.
        assertEquals(429, request(url, RemoteProtocol.PATH_STATE, pin = "1234").first)
        now += 61_000
        assertEquals(200, request(url, RemoteProtocol.PATH_STATE, pin = "1234").first)
    }

    @Test
    fun `a refused command is answered, not reported as done`() {
        // A player that is gone says no; the reply must carry that, or the
        // controller shows a state that never happened.
        val refusing = RemoteServer(
            "127.0.0.1",
            "1234",
            object : RemoteTarget {
                override fun state() = RemoteState(device = "Salón")
                override fun play(url: String, name: String, kind: String) = false
                override fun control(action: String, positionMs: Long?) = false
            },
        ).also { server = it }
        val url = refusing.start()
        assumeNotNull(url)

        val reply = request(
            url!!,
            RemoteProtocol.PATH_COMMAND,
            method = "POST",
            body = RemoteProtocol.commandBody(RemoteCommand(RemoteActions.NEXT)),
        )
        assertEquals(200, reply.first)
        assertTrue(reply.second.contains("\"ok\":false"))

        // And the client tells that apart from a device that vanished.
        val answer = runBlocking {
            RemoteClient("1234").send(url, RemoteCommand(RemoteActions.NEXT))
        }
        assertEquals(false, answer?.ok)
    }

    @Test
    fun `a target that throws is answered and the server stays up`() {
        // A crash in one client thread would kill the process that hosts the
        // server, so a failing target has to be a failed request, not an exit.
        val started = RemoteServer(
            "127.0.0.1",
            "1234",
            object : RemoteTarget {
                override fun state() = error("boom")
                override fun play(url: String, name: String, kind: String) = error("boom")
                override fun control(action: String, positionMs: Long?) = error("boom")
            },
        ).also { server = it }
        val url = started.start()
        assumeNotNull(url)

        assertEquals(500, request(url!!, RemoteProtocol.PATH_STATE).first)
        assertEquals(
            500,
            request(
                url,
                RemoteProtocol.PATH_COMMAND,
                method = "POST",
                body = RemoteProtocol.commandBody(RemoteCommand(RemoteActions.PAUSE)),
            ).first,
        )
        // Still listening after both failures.
        assertEquals(401, request(url, RemoteProtocol.PATH_STATE, pin = null).first)
    }

    @Test
    fun `the client speaks the same protocol`() = runBlocking {
        val url = start()
        val client = RemoteClient("1234")

        assertEquals("Salón", client.state(url)?.device)
        assertTrue(
            client.send(
                url,
                RemoteCommand(RemoteActions.PLAY, url = "http://panel/2.ts", name = "Movies"),
            )?.ok == true,
        )
        assertEquals("http://panel/2.ts", played.single().first)

        // A wrong PIN is "no answer", never a crash.
        assertEquals(null, RemoteClient("0000").state(url))
        assertEquals(null, RemoteClient("0000").send(url, RemoteCommand(RemoteActions.PAUSE)))
    }

    @Test
    fun `companion commands need the pin and reach the target`() {
        val url = start()
        val body = RemoteProtocol.commandBody(
            RemoteCommand(RemoteActions.NAVIGATE, target = RemoteNavigation.GUIDE),
        )
        assertEquals(401, request(url, RemoteProtocol.PATH_COMMAND, method = "POST", pin = null, body = body).first)
        assertEquals(200, request(url, RemoteProtocol.PATH_COMMAND, method = "POST", body = body).first)
        assertEquals(RemoteNavigation.GUIDE, companion.single().target)
    }

    @Test
    fun `search text is cleaned before it reaches the target`() {
        val url = start()
        val body = RemoteProtocol.commandBody(RemoteCommand(RemoteActions.SEARCH, text = "  la liga\n"))
        assertEquals(200, request(url, RemoteProtocol.PATH_COMMAND, method = "POST", body = body).first)
        assertEquals("la liga", companion.single().text)
    }

    @Test
    fun `multiview carries the chosen channel to the target`() {
        val url = start()
        val body = RemoteProtocol.commandBody(
            RemoteCommand(RemoteActions.MULTIVIEW, streamId = 9L, name = "News"),
        )
        assertEquals(200, request(url, RemoteProtocol.PATH_COMMAND, method = "POST", body = body).first)
        assertEquals(9L, companion.single().streamId)
        assertEquals("News", companion.single().name)
    }

    @Test
    fun `destinations outside the list and empty searches are refused`() {
        val url = start()
        fun send(command: RemoteCommand) = request(
            url,
            RemoteProtocol.PATH_COMMAND,
            method = "POST",
            body = RemoteProtocol.commandBody(command),
        ).first

        assertEquals(400, send(RemoteCommand(RemoteActions.NAVIGATE, target = "http://evil")))
        assertEquals(400, send(RemoteCommand(RemoteActions.NAVIGATE)))
        assertEquals(400, send(RemoteCommand(RemoteActions.SEARCH, text = "   ")))
        assertEquals(400, send(RemoteCommand(RemoteActions.MULTIVIEW)))
        assertTrue(companion.isEmpty())
    }

    @Test
    fun `a target from an older build refuses a companion action gracefully`() {
        // A target that predates the companion actions has no override: the
        // server must answer "refused", not crash and not pretend it worked.
        val older = RemoteServer(
            "127.0.0.1",
            "1234",
            object : RemoteTarget {
                override fun state() = RemoteState(device = "Salón")
                override fun play(url: String, name: String, kind: String) = true
                override fun control(action: String, positionMs: Long?) = true
            },
        ).also { server = it }
        val url = older.start()
        assumeNotNull(url)

        val (code, body) = request(
            url!!,
            RemoteProtocol.PATH_COMMAND,
            method = "POST",
            body = RemoteProtocol.commandBody(
                RemoteCommand(RemoteActions.NAVIGATE, target = RemoteNavigation.SEARCH),
            ),
        )
        assertEquals(200, code)
        assertTrue(body.contains("\"ok\":false"))
    }
}
