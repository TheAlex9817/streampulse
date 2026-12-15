package com.iptvplayer

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.iptvplayer.core.data.prefs.TimeshiftStorage
import com.iptvplayer.core.player.timeshift.LiveWindow
import com.iptvplayer.core.player.timeshift.TimeshiftSession
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 5 device verification at the proxy/session boundary: two concurrent
 * sessions on the real device keep isolated directories, serve keyframe-aligned
 * seekable segments and never delete each other's files. Startup reaping keeps
 * active session directories and removes orphans.
 */
@RunWith(AndroidJUnit4::class)
class TimeshiftSessionDeviceTest {

    private lateinit var context: android.content.Context
    private lateinit var upstream: LocalTsServer
    private val sessions = ArrayList<TimeshiftSession>()

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        context = instrumentation.targetContext
        val asset = instrumentation.context.assets.open("timeshift.ts").use { it.readBytes() }
        upstream = LocalTsServer(asset)
        upstream.start()
        // Clear any directory from a previous run before starting new sessions.
        runCatching { TimeshiftSession.reapOrphans(context.cacheDir) }
    }

    @After
    fun tearDown() {
        sessions.forEach { it.close() }
        upstream.stop()
    }

    private fun newSession(): TimeshiftSession =
        TimeshiftSession(
            client = OkHttpClient(),
            storage = TimeshiftStorage.Disk,
            budgetBytes = 128L * 1024 * 1024,
            cacheDir = context.cacheDir,
        ).also { sessions.add(it) }

    private fun waitUntil(timeoutMs: Long = 20_000, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            Thread.sleep(50)
        }
        return condition()
    }

    private fun get(url: String, range: String? = null): Triple<Int, ByteArray, String?> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 3_000
        connection.readTimeout = 10_000
        if (range != null) connection.setRequestProperty("Range", range)
        return try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
            Triple(code, bytes, connection.getHeaderField("Content-Range"))
        } finally {
            connection.disconnect()
        }
    }

    @Test
    fun twoConcurrentSessionsKeepIsolatedKeyframeAlignedWindows() {
        val first = newSession()
        val second = newSession()
        assertTrue(first.id != second.id)
        assertTrue(first.directory != second.directory)

        first.start(upstream.url("/channel-a.ts"))
        val playlistB = second.start(upstream.url("/channel-b.ts"))

        assertTrue(
            "first session should publish its timeshift segments",
            waitUntil { first.segmentCount >= 3 && first.state == LiveWindow.Ended },
        )
        assertTrue(
            "second session should publish its timeshift segments",
            waitUntil { second.segmentCount >= 3 && second.state == LiveWindow.Ended },
        )
        assertEquals(TimeshiftSession.sessionsRoot(context.cacheDir), first.directory.parentFile)
        assertTrue(File(first.directory, "seg_0.ts").isFile)
        assertTrue(File(second.directory, "seg_0.ts").isFile)

        val (code, playlistBytes, _) = get(playlistB)
        assertEquals(200, code)
        val playlist = playlistBytes.toString(Charsets.UTF_8)
        assertTrue(playlist.startsWith("#EXTM3U"))
        assertTrue(playlist.contains("#EXTINF:2.000,"))
        assertTrue(playlist.contains("#EXT-X-ENDLIST"))

        val origin = playlistB.substringBeforeLast('/')
        val (segCode, segment, _) = get("$origin/seg_0.ts")
        assertEquals(200, segCode)
        assertTrue("segment must be whole TS packets", segment.size % 188 == 0)
        assertEquals(0, pidOf(segment, 0))
        assertTrue("segment must start with a keyframe slice", hasIdr(segment))
        // Seek/resume over the loopback segment: range requests still work.
        val (rangeCode, rangeBody, contentRange) = get("$origin/seg_0.ts", range = "bytes=188-")
        assertEquals(206, rangeCode)
        assertEquals(segment.size - 188, rangeBody.size)
        assertNotNull(contentRange)

        first.close()
        assertTrue(waitUntil { !first.directory.exists() })
        assertTrue("second session directory must survive first close", second.directory.isDirectory)
        assertTrue(second.segmentCount >= 3)
        assertEquals(200, get("$origin/seg_0.ts").first)

        val orphan = File(TimeshiftSession.sessionsRoot(context.cacheDir), "device-orphan").apply { mkdirs() }
        File(orphan, "seg_0.ts").writeBytes(ByteArray(16))
        val deleted = TimeshiftSession.reapOrphans(context.cacheDir)
        assertTrue("orphan directory must be reaped", deleted >= 1)
        assertFalse(orphan.exists())
        assertTrue("active second session must not be reaped", second.directory.isDirectory)
    }

    private fun pidOf(segment: ByteArray, index: Int): Int {
        val at = index * 188
        return ((segment[at + 1].toInt() and 0x1F) shl 8) or (segment[at + 2].toInt() and 0xFF)
    }

    private fun hasIdr(segment: ByteArray): Boolean {
        for (index in 0..segment.size - 5) {
            if (segment[index].toInt() == 0 && segment[index + 1].toInt() == 0 &&
                segment[index + 2].toInt() == 1 && (segment[index + 3].toInt() and 0x1F) == 5
            ) {
                return true
            }
        }
        return false
    }
}
