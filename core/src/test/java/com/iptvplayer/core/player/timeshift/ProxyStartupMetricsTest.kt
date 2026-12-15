package com.iptvplayer.core.player.timeshift

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okio.Buffer
import org.junit.Test

/**
 * How long the proxy takes to hand the player a window, on a slow channel.
 *
 * Not an assertion: it prints the numbers the optimizations are judged by. The
 * upstream is throttled to ~1 Mbps, the case where a fixed 512 KB cut hurts.
 */
class ProxyStartupMetricsTest {

    private fun get(url: String): Pair<Int, String> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 1_000
        connection.readTimeout = 10_000
        return try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            code to (stream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "")
        } catch (e: Exception) {
            -1 to ""
        } finally {
            connection.disconnect()
        }
    }

    private fun waitFor(url: String, timeoutMs: Long = 20_000, want: Int = 200): Long {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            if (get(url).first == want) return System.currentTimeMillis() - start
            Thread.sleep(50)
        }
        return -1
    }

    private fun measure(label: String, bytesPerSecond: Int, sliceBytes: Int, sliceMs: Long) {
        val server = okhttp3.mockwebserver.MockWebServer()
        server.start()
        val body = Buffer().write(ByteArray(12 * 1024 * 1024))
        server.enqueue(
            MockResponse().setBody(body)
                .throttleBody(sliceBytes.toLong(), sliceMs, java.util.concurrent.TimeUnit.MILLISECONDS),
        )
        val dir = Files.createTempDirectory("proxy-metrics").toFile()
        val proxy = TimeshiftSession(
            OkHttpClient(),
            com.iptvplayer.core.data.prefs.TimeshiftStorage.Ram,
            64L * 1024 * 1024,
            dir,
        )
        val started = System.currentTimeMillis()
        val url = proxy.start(server.url("/live.ts").toString()) {}

        val first = get(url)
        val startMs = System.currentTimeMillis() - started
        Thread.sleep(8_000)
        val after = get(url)
        val target = Regex("#EXT-X-TARGETDURATION:(\\d+)").find(after.second)?.groupValues?.get(1)
        val segments = Regex("seg_\\d+\\.ts").findAll(after.second).count()
        println(
            "PROXY_METRICS $label first_status=${first.first} first_playlist_ms=$startMs " +
                "after_9s_segments=$segments target=${target}s rate_kbps=${bytesPerSecond * 8 / 1000}",
        )

        proxy.close()
        server.shutdown()
        dir.deleteRecursively()
    }

    @Test
    fun `measure a slow channel`() {
        val server = okhttp3.mockwebserver.MockWebServer()
        server.start()
        // ~131 KB/s, delivered in 13 KB slices: a 1 Mbps channel.
        val body = Buffer().write(ByteArray(3 * 1024 * 1024))
        server.enqueue(MockResponse().setBody(body).throttleBody(13_107, 100, java.util.concurrent.TimeUnit.MILLISECONDS))

        val dir = Files.createTempDirectory("proxy-metrics").toFile()
        val proxy = TimeshiftSession(
            OkHttpClient(),
            com.iptvplayer.core.data.prefs.TimeshiftStorage.Ram,
            64L * 1024 * 1024,
            dir,
        )
        val started = System.currentTimeMillis()
        val url = proxy.start(server.url("/live.ts").toString()) {}
        val origin = url.substringBeforeLast('/')

        val firstStatus = get(url)
        val firstOk = if (firstStatus.first == 200) 0L else waitFor(url)
        val firstPlaylistMs = System.currentTimeMillis() - started

        Thread.sleep(8_000)
        val after = get(url)
        val segmentMs = waitFor("$origin/seg_0.ts")
        val firstSegmentMs = System.currentTimeMillis() - started

        val target = Regex("#EXT-X-TARGETDURATION:(\\d+)").find(after.second)?.groupValues?.get(1)
        val segments = Regex("seg_\\d+\\.ts").findAll(after.second).count()
        println(
            "PROXY_METRICS first_status=${firstStatus.first} first_ok_at=${if (firstOk >= 0) firstOk else "5503s?"} " +
                "first_playlist_200_after=${firstPlaylistMs}ms first_segment=${firstSegmentMs}ms " +
                "after_10s_segments=$segments target=${target}s",
        )

        proxy.close()
        server.shutdown()
        dir.deleteRecursively()
    }

    @Test
    fun `measure a fast channel`() {
        // ~8 Mbps in 64 KB slices.
        measure("fast-8Mbps", bytesPerSecond = 1_000_000, sliceBytes = 64 * 1024, sliceMs = 65)
    }
}
