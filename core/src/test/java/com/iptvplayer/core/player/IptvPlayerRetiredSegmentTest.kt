package com.iptvplayer.core.player

import android.net.Uri
import android.os.Looper
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.AppSettings
import com.iptvplayer.core.data.prefs.TimeshiftStorage
import com.iptvplayer.core.player.timeshift.TimeshiftSession
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Behavioral probe of the retired-segment recovery.
 *
 * The real [Player.Listener.onPlayerError] is driven with an HTTP 404 whose URL
 * belongs, or not, to the loopback window. Playback is never started: the
 * window is a real [TimeshiftSession] with a hanging upstream, and the player's
 * private state is seeded. The main looper runs on Robolectric's virtual clock,
 * so there are no sleeps and no external network.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IptvPlayerRetiredSegmentTest {

    private lateinit var player: IptvPlayer
    private lateinit var upstream: MockWebServer
    private lateinit var session: TimeshiftSession
    private lateinit var origin: String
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
        origin = session.start(upstream.url("/live.ts").toString()).substringBeforeLast('/')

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
                PlaybackAttempt("http://backup/live.ts", null),
            ),
        )
        setField("attemptIndex", 0)
        setField("timeshift", session)
        // Move the virtual clock off zero: the cooldown timestamp recorded by
        // the first reload must mean "a recovery happened", not "never".
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
    }

    @After
    fun tearDown() {
        player.release()
        upstream.shutdown()
    }

    @Test
    fun `a 404 under the loopback origin silently reloads the window once`() {
        failWith(notFound("$origin/seg_5.ts"))

        // The reload keeps the source and says nothing: it is the app's own
        // window, not a provider failure.
        assertEquals(PlaybackStatus.Buffering, player.state.value.status)
        assertEquals("the attempt must not be spent", 0, player.state.value.attempt)
        assertEquals("no source event for the app's own window", emptyList<SourceEvent>(), events)
        assertSame(session, field("timeshift"))
        assertEquals(
            session.source()?.playlistUrl,
            player.exoPlayer.currentMediaItem?.localConfiguration?.uri?.toString(),
        )

        // The same error again inside the cooldown is not reloaded again: the
        // ladder takes over instead (and advances the source).
        failWith(notFound("$origin/seg_5.ts"))
        assertEquals(listOf(SourceEvent.FAILED), events)
        assertEquals(1, player.state.value.attempt)
    }

    @Test
    fun `a 404 outside the loopback origin is left to the ladder`() {
        failWith(notFound("http://panel/live/1.ts"))

        assertEquals(listOf(SourceEvent.FAILED), events)
        assertEquals(1, player.state.value.attempt)
    }

    // --- harness -----------------------------------------------------------

    private fun notFound(url: String): PlaybackException {
        val cause = HttpDataSource.InvalidResponseCodeException(
            404,
            "Not Found",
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
