package com.iptvplayer.core.data.remote

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The portal is allowed to fail: HTTP errors, a rejected MAC and non-JSON
 * answers must surface as [XtreamException] (the type the importer records in
 * the playlist row), never as a null token or an empty list that would wipe
 * the stored channels and report success.
 */
class StalkerClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: StalkerClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = StalkerClient(OkHttpClient())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private val portalUrl: String
        get() = server.url("/").toString().trimEnd('/')

    private val mac = "00:1A:79:12:34:56"

    /** Same cap as the client, for the truncation fixture. */
    private val maxPages = 100

    private fun channelJson(id: Int) =
        """{ "id": "$id", "name": "Channel $id", "cmd": "ffmpeg http://stream/$id" }"""

    private fun page(maxPage: Int?, ids: List<Int>): String {
        val maxField = maxPage?.let { """, "max_page": $it""" } ?: ""
        val items = ids.joinToString(", ") { channelJson(it) }
        return """{ "js": { "total_items": ${ids.size}$maxField, "data": [ $items ] } }"""
    }

    private fun enqueue(body: String) {
        server.enqueue(MockResponse().setBody(body))
    }

    private suspend fun errorOf(block: suspend () -> Any?): String {
        val error = runCatching { block() }.exceptionOrNull()
        return error?.message ?: "no error was raised"
    }

    // -------------------------------------------------------------- handshake

    @Test
    fun `handshake returns the token and sends the MAC`() = runTest {
        enqueue("""{ "js": { "token": "abc123" } }""")

        val token = client.handshake(portalUrl, mac)

        assertEquals("abc123", token)
        val path = server.takeRequest().path ?: "no request was made"
        assertTrue("expected the handshake path, saw $path", path.startsWith("/portal.php?action=handshake&mac="))
    }

    @Test
    fun `handshake raises on an HTTP error`() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))

        val message = errorOf { client.handshake(portalUrl, mac) }

        assertTrue(message.contains("HTTP 500"))
    }

    @Test
    fun `handshake raises when the portal answers without a token`() = runTest {
        // A wrong MAC answers HTTP 200 with no token in `js`.
        enqueue("""{ "js": { "msg": "MAC missing" } }""")

        val message = errorOf { client.handshake(portalUrl, mac) }

        assertTrue(message.contains("MAC"))
    }

    @Test
    fun `handshake raises when the answer is not JSON`() = runTest {
        enqueue("<html>portal is broken</html>")

        val message = errorOf { client.handshake(portalUrl, mac) }

        assertTrue(message.contains("valid response"))
    }

    // ----------------------------------------------------------- liveChannels

    @Test
    fun `liveChannels raises on an HTTP error`() = runTest {
        server.enqueue(MockResponse().setResponseCode(503))

        val message = errorOf { client.liveChannels(portalUrl, token = null, mac) }

        assertTrue(message.contains("HTTP 503"))
    }

    @Test
    fun `liveChannels raises when the portal returns no channel list`() = runTest {
        enqueue("""{ "js": { "msg": "error" } }""")

        val message = errorOf { client.liveChannels(portalUrl, token = null, mac) }

        assertTrue(message.contains("channel list") || message.contains("Unexpected response"))
    }

    @Test
    fun `liveChannels keeps the single-page behaviour without pagination fields`() = runTest {
        enqueue(page(maxPage = null, ids = listOf(1, 2)))

        val channels = client.liveChannels(portalUrl, token = null, mac)

        assertEquals(listOf("1", "2"), channels.map { it.id })
        assertEquals("ffmpeg http://stream/1", channels[0].cmd)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `liveChannels follows max_page and collects every page`() = runTest {
        enqueue(page(maxPage = 3, ids = listOf(1, 2)))
        enqueue(page(maxPage = 3, ids = listOf(3, 4)))
        enqueue(page(maxPage = 3, ids = listOf(5)))

        val channels = client.liveChannels(portalUrl, token = "tok", mac)

        assertEquals(listOf("1", "2", "3", "4", "5"), channels.map { it.id })
        assertEquals(3, server.requestCount)
        // Each page is requested with an increasing `p` parameter.
        (0 until 3).map { server.takeRequest().path }.forEachIndexed { index, path ->
            val seen = path ?: "no request"
            assertTrue("page ${index + 1} must carry p=${index + 1}, saw $seen", seen.contains("p=${index + 1}"))
        }
    }

    @Test
    fun `liveChannels stops at the hard page cap`() = runTest {
        // A miscounting portal claims thousands of pages; the cap must bound
        // the loop so the import cannot hang forever.
        repeat(maxPages) { enqueue(page(maxPage = 9999, ids = listOf(it))) }

        val channels = client.liveChannels(portalUrl, token = null, mac)

        assertEquals(maxPages, channels.size)
        assertEquals(maxPages, server.requestCount)
    }

    @Test
    fun `liveChannels stops when a repeated page adds nothing new`() = runTest {
        enqueue(page(maxPage = 5, ids = listOf(1, 2)))
        // The portal keeps serving the same page; the ids dedupe and we stop.
        repeat(2) { enqueue(page(maxPage = 5, ids = listOf(1, 2))) }

        val channels = client.liveChannels(portalUrl, token = null, mac)

        assertEquals(listOf("1", "2"), channels.map { it.id })
        assertEquals(2, server.requestCount)
    }
}
