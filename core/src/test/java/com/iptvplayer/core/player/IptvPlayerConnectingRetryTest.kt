package com.iptvplayer.core.player

import android.net.Uri
import android.os.Looper
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.AppSettings
import com.iptvplayer.core.data.prefs.TimeshiftStorage
import com.iptvplayer.core.player.timeshift.LiveWindow
import com.iptvplayer.core.player.timeshift.LiveWindowMachine
import com.iptvplayer.core.player.timeshift.TimeshiftSession
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Behavioral probe of the loopback 503 while a timeshift window is connecting.
 *
 * The proxy answers 503 once its first-segment wait expires because the ring is
 * still empty, not because the source is dead. Every ladder attempt maps to the
 * same loopback URL while the window is connecting, and a 503 is an HTTP status
 * error the reconnect policy does not retry, so the ladder exhausts on the same
 * playlist instead of giving the upstream time to publish its first segment.
 *
 * Playback is never started: the window is a real [TimeshiftSession] with a
 * hanging upstream, and the real [Player.Listener.onPlayerError] is driven
 * directly on Robolectric's virtual clock. No sleeps, no external network.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IptvPlayerConnectingRetryTest {

    private lateinit var player: IptvPlayer
    private lateinit var upstream: MockWebServer
    private lateinit var session: TimeshiftSession
    private val events = ArrayList<SourceEvent>()

    @Before
    fun setUp() {
        upstream = MockWebServer()
        upstream.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        upstream.start()
        val context = RuntimeEnvironment.getApplication()
        session = TimeshiftSession(
            client = OkHttpClient(),
            storage = TimeshiftStorage.Ram,
            budgetBytes = 16L * 1024 * 1024,
            cacheDir = context.cacheDir,
            cleanupExecutor = Executor { it.run() },
        )
        session.start(upstream.url("/live.ts").toString())

        val settings = AppSettings(
            useHardwareDecoding = true,
            timeshiftEnabled = false,
            timeshiftStorage = TimeshiftStorage.Ram,
            bufferSizeMs = 1_500,
            lowLatencyMode = true,
        )
        player = IptvPlayer(context, OkHttpClient(), "ua", settings, enableCast = false)
        player.onSourceObservation = { events += it.event }
        setField("current", playable("http://panel/live/1.ts"))
        setField(
            "attempts",
            listOf(
                PlaybackAttempt("http://panel/live/1.ts", null),
                PlaybackAttempt("http://panel/live/1.ts", MimeTypes.APPLICATION_M3U8),
                PlaybackAttempt("http://backup/live.ts", null),
            ),
        )
        setField("attemptIndex", 0)
        setField("timeshift", session)
    }

    @After
    fun tearDown() {
        player.release()
        upstream.shutdown()
    }

    @Test
    fun `while connecting every ladder attempt re-opens the same loopback playlist`() {
        val connecting = session.source()!!
        assertEquals(LiveWindow.Connecting, connecting.state)
        assertFalse(connecting.hasSegments)
        assertTrue("a slow start is still the proxy's to answer", connecting.servesProxy)

        val ladder = PlaybackLadder.build(
            primaryUrl = "http://panel/live/1.ts",
            primaryHints = listOf(null, MimeTypes.VIDEO_MP2T, MimeTypes.APPLICATION_M3U8),
            alternatives = listOf("http://backup/live.ts"),
        )
        val opened = ladder.map {
            playbackSource(connecting, it, fallbackUrl = "http://panel/live/1.ts")
        }
        assertEquals(
            "no ladder entry can reach the upstream while the proxy is connecting",
            List(ladder.size) { connecting.playlistUrl },
            opened.map { it.url },
        )
        assertTrue(opened.all { it.mimeHint == MimeTypes.APPLICATION_M3U8 })
        // The proxy's answer is an HTTP status error, which the reconnect
        // policy does not retry: that pair is the exhaustion.
        assertFalse(ReconnectPolicy.isRetriable(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
    }

    @Test
    fun `a loopback 503 while connecting retries the same attempt instead of the ladder`() {
        failWith(serviceUnavailable(playlistUrl()))

        assertEquals("the attempt must not be spent", 0, player.state.value.attempt)
        assertEquals(PlaybackStatus.Buffering, player.state.value.status)
        assertEquals(listOf(SourceEvent.INTERRUPTED), events)
        assertEquals(1, field("networkRetries"))

        // The retry is scheduled with backoff, not run in a busy loop...
        idle(1_999)
        assertEquals(1, field("networkRetries"))
        // ...and when it runs it re-opens the same loopback window.
        idle(1)
        assertEquals(0, field("attemptIndex"))
        assertEquals(playlistUrl(), currentItemUrl())
        assertEquals(listOf(SourceEvent.INTERRUPTED), events)
    }

    @Test
    fun `the proxy wait is bounded and an exhausted backoff hands the attempt to the ladder`() {
        setField("networkRetries", ReconnectPolicy.MAX_ATTEMPTS)

        failWith(serviceUnavailable(playlistUrl()))

        assertEquals(listOf(SourceEvent.FAILED), events)
        assertEquals(1, player.state.value.attempt)
        assertEquals(0, field("networkRetries"))
    }

    @Test
    fun `a 503 from the real upstream is still left to the ladder`() {
        failWith(serviceUnavailable("http://panel/live/1.ts"))

        assertEquals(listOf(SourceEvent.FAILED), events)
        assertEquals(1, player.state.value.attempt)
    }

    @Test
    fun `a loopback 503 after the window failed still falls back direct`() {
        failWindow()

        failWith(serviceUnavailable(playlistUrl()))

        assertNull("the failed window must be dropped", field("timeshift"))
        assertTrue(field("directLiveFallback") as Boolean)
        assertEquals(listOf(SourceEvent.INTERRUPTED), events)
        assertEquals("http://panel/live/1.ts", currentItemUrl())
    }

    // --- harness -----------------------------------------------------------

    private fun playlistUrl(): String = session.source()!!.playlistUrl

    private fun currentItemUrl(): String? =
        player.exoPlayer.currentMediaItem?.localConfiguration?.uri?.toString()

    private fun idle(ms: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    }

    /** Fails the window's upstream without waiting: the state machine is real. */
    private fun failWindow() {
        val window = TimeshiftSession::class.java.getDeclaredField("window")
        window.isAccessible = true
        (window.get(session) as LiveWindowMachine).onUpstreamFailed()
    }

    private fun serviceUnavailable(url: String): PlaybackException {
        val cause = HttpDataSource.InvalidResponseCodeException(
            503,
            "Service Unavailable",
            null,
            emptyMap<String, List<String>>(),
            DataSpec(Uri.parse(url)),
            ByteArray(0),
        )
        return PlaybackException(
            "load failed",
            cause,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        )
    }

    private fun failWith(error: PlaybackException) {
        (field("playerListener") as Player.Listener).onPlayerError(error)
    }

    private fun playable(url: String): Any {
        val type = Class.forName("com.iptvplayer.core.player.IptvPlayer\$Playable")
        val constructor = type.getDeclaredConstructor(String::class.java, StreamKind::class.java)
        constructor.isAccessible = true
        return constructor.newInstance(url, StreamKind.LIVE)
    }

    private fun field(name: String): Any? {
        val field = IptvPlayer::class.java.getDeclaredField(name)
        field.isAccessible = true
        return field.get(player)
    }

    private fun setField(name: String, value: Any?) {
        val field = IptvPlayer::class.java.getDeclaredField(name)
        field.isAccessible = true
        field.set(player, value)
    }
}
