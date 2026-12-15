package com.iptvplayer.core.player.timeshift

import com.iptvplayer.core.data.prefs.TimeshiftStorage
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The proxy wraps the live connection: after start() it must be Connecting (not
 * still Stopped), so a refused upstream redirects instead of hanging in 503.
 */
class TimeshiftProxyTest {

    private fun status(url: String): Pair<Int, String?> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 2_000
        connection.readTimeout = 8_000
        return try {
            val code = connection.responseCode
            code to connection.getHeaderField("Location")
        } finally {
            connection.disconnect()
        }
    }

    @Test
    fun `a refused upstream after start redirects to the real stream`() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(500))
        server.start()
        val dir = Files.createTempDirectory("timeshift-proxy-test").toFile()
        val proxy = TimeshiftProxy(
            client = OkHttpClient(),
            storage = TimeshiftStorage.Ram,
            budgetBytes = 16L * 1024 * 1024,
            directory = dir,
        )
        try {
            val upstream = server.url("/live.ts").toString()
            val playlistUrl = proxy.start(upstream) {}

            val deadline = System.currentTimeMillis() + 9_000
            var result = status(playlistUrl)
            // Before the fix the wait loop does not exit early because Stopped
            // is not a closed window, so the first answer is a late 503.
            while (result.first == 503 && System.currentTimeMillis() < deadline) {
                Thread.sleep(50)
                result = status(playlistUrl)
            }

            assertEquals(302, result.first)
            assertEquals(upstream, result.second)
        } finally {
            proxy.stop()
            server.shutdown()
            dir.deleteRecursively()
        }
    }
}
