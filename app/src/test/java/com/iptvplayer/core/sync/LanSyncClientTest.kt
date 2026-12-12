package com.iptvplayer.core.sync

import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** The receiving half of the LAN transfer: the payload, or an error. */
class LanSyncClientTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `the payload is fetched whole`() = runBlocking {
        val payload = """{"playlists":[{"name":"one"}],"version":1}"""
        server.enqueue(MockResponse().setBody(payload))

        assertEquals(payload, LanSyncClient.fetch(server.url("/token").toString()))
    }

    @Test
    fun `a refused address is an error, not an empty payload`() {
        server.enqueue(MockResponse().setResponseCode(404))
        try {
            runBlocking { LanSyncClient.fetch(server.url("/wrong-token").toString()) }
            fail("a 404 must not look like an empty backup")
        } catch (_: IOException) {
            // The restore path then reports the failure instead of wiping data.
        }
    }
}
