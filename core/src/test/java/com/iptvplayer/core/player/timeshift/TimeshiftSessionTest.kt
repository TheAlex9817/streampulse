package com.iptvplayer.core.player.timeshift

import androidx.media3.common.MimeTypes
import com.iptvplayer.core.data.prefs.TimeshiftStorage
import com.iptvplayer.core.player.PlaybackAttempt
import com.iptvplayer.core.player.playbackSource
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** End-to-end behaviour of a per-player timeshift session over real sockets. */
class TimeshiftSessionTest {

    private val roots = ArrayList<File>()
    private val servers = ArrayList<MockWebServer>()

    @After
    fun cleanup() {
        servers.forEach { runCatching { it.shutdown() } }
        roots.forEach { it.deleteRecursively() }
    }

    private fun tempRoot(): File = Files.createTempDirectory("timeshift-session-test").toFile().also {
        roots.add(it)
    }

    private fun serve(bytes: ByteArray): MockWebServer {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(Buffer().write(bytes)))
        server.start()
        servers.add(server)
        return server
    }

    private fun session(
        cacheRoot: File,
        storage: TimeshiftStorage = TimeshiftStorage.Disk,
        cleanup: Executor? = null,
    ): TimeshiftSession {
        return if (cleanup == null) {
            TimeshiftSession(
                client = OkHttpClient(),
                storage = storage,
                budgetBytes = 16L * 1024 * 1024,
                cacheDir = cacheRoot,
            )
        } else {
            TimeshiftSession(
                client = OkHttpClient(),
                storage = storage,
                budgetBytes = 16L * 1024 * 1024,
                cacheDir = cacheRoot,
                cleanupExecutor = cleanup,
            )
        }
    }

    private fun waitUntil(timeoutMs: Long = 8_000, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            Thread.sleep(25)
        }
        return condition()
    }

    private fun get(url: String): Triple<Int, ByteArray, String?> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 2_000
        connection.readTimeout = 8_000
        return try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            Triple(code, stream?.use { it.readBytes() } ?: ByteArray(0), connection.getHeaderField("Location"))
        } finally {
            connection.disconnect()
        }
    }

    @Test
    fun `a refused upstream fails before the first segment and falls back direct`() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(500))
        server.start()
        servers.add(server)
        val root = tempRoot()
        val session = session(root)
        val failed = CountDownLatch(1)
        try {
            val upstream = server.url("/live.ts").toString()
            val playlist = session.start(upstream, onState = {
                if (it == LiveWindow.Failed) failed.countDown()
            })
            assertTrue("proxy must report Failed", failed.await(5, TimeUnit.SECONDS))
            assertEquals(LiveWindow.Failed, session.state)
            val source = session.source()
            assertNotNull(source)
            assertEquals(upstream, source!!.upstreamUrl)
            assertFalse("failed proxy without segments must not be opened", source.servesProxy)
            assertTrue(session.directory.startsWith(TimeshiftSession.sessionsRoot(root)))

            // The loopback safety net still redirects an in-flight request.
            waitUntil(3_000) { get(playlist).first == 302 }
            val (code, _, location) = get(playlist)
            assertEquals(302, code)
            assertEquals(upstream, location)
        } finally {
            session.close()
            assertTrue(waitUntil { !session.directory.exists() })
        }
    }

    @Test
    fun `keyframe aligned segments serve HLS with PTS durations and PAT PMT prefixes`() {
        val frames = listOf(
            TsFixture.Frame(pts = 0, keyframe = true),
            TsFixture.Frame(pts = 45_000, keyframe = false),
            TsFixture.Frame(pts = 90_000, keyframe = false),
            TsFixture.Frame(pts = 180_000, keyframe = true),
            TsFixture.Frame(pts = 225_000, keyframe = false),
            TsFixture.Frame(pts = 360_000, keyframe = true),
            TsFixture.Frame(pts = 405_000, keyframe = false),
        )
        val server = serve(TsFixture.stream(frames))
        val root = tempRoot()
        val session = session(root)
        try {
            val playlistUrl = session.start(server.url("/live.ts").toString())
            assertTrue("three segments should publish", waitUntil { session.segmentCount == 3 })
            val (code, body, _) = get(playlistUrl)
            assertEquals(200, code)
            val playlist = body.toString(Charsets.UTF_8)
            assertTrue(playlist.contains("#EXTINF:2.000,"))
            assertTrue(playlist.contains("#EXTINF:0.500,"))
            assertTrue(playlist.contains("#EXT-X-TARGETDURATION:2"))
            assertTrue(playlist.contains("seg_0.ts"))

            val origin = playlistUrl.substringBeforeLast('/')
            val (segCode, segment, _) = get("$origin/seg_0.ts")
            assertEquals(200, segCode)
            assertEquals(0, TsFixture.packetPid(segment, 0))
            assertEquals(TsFixture.PMT_PID, TsFixture.packetPid(segment, 1))
            assertEquals(TsFixture.VIDEO_PID, TsFixture.packetPid(segment, 2))
            assertTrue(segment.containsBytes(byteArrayOf(0, 0, 0, 1, 0x65)))
            assertTrue(File(session.directory, "seg_0.ts").isFile)
        } finally {
            session.close()
            assertTrue(waitUntil { !session.directory.exists() })
        }
    }

    @Test
    fun `two concurrent sessions never delete each other's segments`() {
        val frames = listOf(
            TsFixture.Frame(pts = 0, keyframe = true),
            TsFixture.Frame(pts = 90_000, keyframe = false),
            TsFixture.Frame(pts = 180_000, keyframe = true),
        )
        val stream = TsFixture.stream(frames)
        val serverA = serve(stream)
        val serverB = serve(stream)
        val root = tempRoot()
        val first = session(root)
        val second = session(root)
        try {
            assertTrue(first.id != second.id)
            assertTrue(first.directory != second.directory)
            first.start(serverA.url("/a.ts").toString())
            val playlistB = second.start(serverB.url("/b.ts").toString())
            assertTrue(waitUntil { first.segmentCount > 0 })
            assertTrue(waitUntil { second.segmentCount > 0 })
            assertTrue(File(first.directory, "seg_0.ts").isFile)
            assertTrue(File(second.directory, "seg_0.ts").isFile)

            first.close()
            assertTrue("closing one session must delete its own directory", waitUntil { !first.directory.exists() })
            assertTrue("the other session's directory must survive", second.directory.exists())
            assertTrue(File(second.directory, "seg_0.ts").isFile)
            assertTrue(second.segmentCount > 0)
            val (code, _, _) = get(playlistB)
            assertEquals(200, code)
            val origin = playlistB.substringBeforeLast('/')
            assertEquals(200, get("$origin/seg_0.ts").first)
        } finally {
            second.close()
            assertTrue(waitUntil { !second.directory.exists() })
        }
    }

    @Test
    fun `an ended window with an empty ring is not opened through the proxy`() {
        val ended = TimeshiftSource(
            playlistUrl = "http://127.0.0.1:9000/index.m3u8",
            upstreamUrl = "http://panel/live/1.ts",
            state = LiveWindow.Ended,
            hasSegments = false,
        )
        // The provider closed before publishing anything: the loopback window
        // can never serve a segment, so the player must open the real upstream
        // and the ladder must be free to try the real alternative URLs.
        assertFalse(ended.servesProxy)
        val chosen = playbackSource(
            ended,
            PlaybackAttempt("http://panel/live/1.ts", MimeTypes.VIDEO_MP2T),
            fallbackUrl = "http://panel/live/1.ts",
        )
        assertEquals("http://panel/live/1.ts", chosen.url)

        // An ended window that still holds segments keeps draining on loopback.
        assertTrue(ended.copy(hasSegments = true).servesProxy)
    }

    @Test
    fun `connecting, live and failed windows keep their proxy choice`() {
        val base = TimeshiftSource(
            playlistUrl = "http://127.0.0.1:9000/index.m3u8",
            upstreamUrl = "http://panel/live/1.ts",
            state = LiveWindow.Connecting,
            hasSegments = false,
        )
        assertTrue("a slow start still waits on the proxy", base.servesProxy)
        assertTrue(base.copy(state = LiveWindow.Live).servesProxy)
        assertTrue(base.copy(state = LiveWindow.Failed, hasSegments = true).servesProxy)
        assertFalse(base.copy(state = LiveWindow.Failed).servesProxy)
        assertFalse(base.copy(state = LiveWindow.Stopped).servesProxy)
    }

    @Test
    fun `a 404 under the window's own origin is a retired segment, not a source failure`() {
        val playlist = "http://127.0.0.1:9000/index.m3u8"
        assertTrue(isRetiredTimeshiftSegment(404, "http://127.0.0.1:9000/seg_7.ts", playlist))
        // The upstream's own 404 is a real source failure.
        assertFalse(isRetiredTimeshiftSegment(404, "http://panel/live/1.ts", playlist))
        // Another session's loopback (a rebuilt window) is not this window.
        assertFalse(isRetiredTimeshiftSegment(404, "http://127.0.0.1:9001/seg_7.ts", playlist))
        // Other proxy statuses are not a retired segment.
        assertFalse(isRetiredTimeshiftSegment(503, "http://127.0.0.1:9000/index.m3u8", playlist))
        assertFalse(isRetiredTimeshiftSegment(404, null, playlist))
        assertFalse(isRetiredTimeshiftSegment(404, "http://127.0.0.1:9000/seg_7.ts", null))
    }

    @Test
    fun `close defers session directory deletion to the cleanup executor`() {
        val root = tempRoot()
        val queued = ArrayList<Runnable>()
        val session = session(root, cleanup = Executor { queued.add(it) })
        val directory = session.directory
        assertTrue(directory.isDirectory)
        File(directory, "seg_0.ts").writeBytes(ByteArray(16))

        session.close()

        assertTrue("close must not delete on the calling thread", directory.isDirectory)
        assertEquals(1, queued.size)
        queued.removeAt(0).run()
        assertFalse(directory.exists())
    }

    @Test
    fun `startup reaping removes orphan directories and keeps active ones`() {
        val root = tempRoot()
        val sessionsRoot = TimeshiftSession.sessionsRoot(root)
        val orphan = File(sessionsRoot, "orphan-session")
        orphan.mkdirs()
        File(orphan, "seg_0.ts").writeBytes(ByteArray(8))
        val keep = File(sessionsRoot, "keep-session")
        keep.mkdirs()
        File(keep, "seg_0.ts").writeBytes(ByteArray(8))
        val session = session(root)
        try {
            assertTrue(session.directory.isDirectory)
            val deleted = TimeshiftSession.reapOrphans(root, activeSessionIds = setOf("keep-session"))
            assertEquals(1, deleted)
            assertFalse(orphan.exists())
            assertTrue(keep.isDirectory)
            assertTrue(session.directory.isDirectory)
        } finally {
            session.close()
        }
    }

    @Test
    fun `Ram storage also keeps its own directory isolated`() {
        val root = tempRoot()
        val session = session(root, storage = TimeshiftStorage.Ram)
        try {
            assertTrue(session.id.isNotBlank())
            assertEquals(session.id, session.directory.name)
        } finally {
            session.close()
        }
    }
}
