package com.iptvplayer.core.player

import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.Player
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.AppSettings
import com.iptvplayer.core.data.prefs.TimeshiftStorage
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Behavioral probe of the bounded retry that reopens an ended live window.
 *
 * Real playback is never started: the player's private window state is seeded,
 * the real [Player.Listener] is driven directly and the main looper is idled on
 * Robolectric's virtual clock. The retry is observed through the source
 * observations it emits, so no sleeps and no network are needed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IptvPlayerReopenEndedTest {

    private lateinit var player: IptvPlayer
    private val events = ArrayList<SourceEvent>()

    @Before
    fun setUp() {
        val settings = AppSettings(
            useHardwareDecoding = true,
            timeshiftEnabled = false,
            timeshiftStorage = TimeshiftStorage.Ram,
            bufferSizeMs = 1_500,
            lowLatencyMode = true,
        )
        player = IptvPlayer(
            RuntimeEnvironment.getApplication(),
            OkHttpClient(),
            "ua",
            settings,
            enableCast = false,
        )
        player.onSourceObservation = { events += it.event }
        setField("current", playable("http://127.0.0.1:1/live.ts"))
        setField("attempts", listOf(PlaybackAttempt("http://127.0.0.1:1/live.ts", null)))
        setField("attemptIndex", 0)
        // Robolectric's clock starts near zero. A cooldown timestamp must be
        // positive to mean "a recovery happened"; zero means "never", which
        // would let every end reconnect immediately.
        idle(60_000)
    }

    @After
    fun tearDown() {
        player.release()
    }

    @Test
    fun `no retry before the cooldown remainder, exactly one at expiry`() {
        seedCooldown(msAgo = 29_000)
        endPlayback()

        idle(999)
        assertEquals("retry fired early", emptyList<SourceEvent>(), events)

        idle(1)
        assertEquals(listOf(SourceEvent.INTERRUPTED), events)
        assertEquals(PlaybackStatus.Buffering, player.state.value.status)
    }

    @Test
    fun `repeated ended events share one pending retry`() {
        seedCooldown(msAgo = 29_900)
        endPlayback()
        endPlayback()
        endPlayback()

        idle(100)
        assertEquals("one retry per end, not one per event", listOf(SourceEvent.INTERRUPTED), events)
    }

    @Test
    fun `an end with the cooldown free reconnects immediately`() {
        // lastStallRecoveryMs is 0 on a fresh player: nothing to wait for.
        endPlayback()
        assertEquals(listOf(SourceEvent.INTERRUPTED), events)
    }

    @Test
    fun `play cancels the pending retry`() {
        val upstream = MockWebServer()
        upstream.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        upstream.start()
        try {
            seedCooldown(msAgo = 29_900)
            endPlayback()
            player.play(url = upstream.url("/next.ts").toString(), kind = StreamKind.LIVE)
            idle(1_000)
            assertEquals(emptyList<SourceEvent>(), events)
        } finally {
            upstream.shutdown()
        }
    }

    @Test
    fun `release cancels the pending retry`() {
        seedCooldown(msAgo = 29_900)
        endPlayback()
        player.release()
        idle(1_000)
        assertEquals(emptyList<SourceEvent>(), events)
    }

    @Test
    fun `a retry after a pause reopens the window without resuming it`() {
        seedCooldown(msAgo = 29_900)
        endPlayback()
        player.pause()

        idle(100)
        assertEquals(listOf(SourceEvent.INTERRUPTED), events)
        assertFalse("the retry must not override the viewer's pause", player.exoPlayer.playWhenReady)
    }

    @Test
    fun `an exhausted recovery budget surfaces the failure instead of retrying`() {
        val budget = field("recoveryBudget") as RecoveryBudget
        budget.recordRecovery()
        budget.recordRecovery()
        seedCooldown(msAgo = 29_900)
        endPlayback()

        idle(100)
        assertEquals(listOf(SourceEvent.FAILED), events)
        assertEquals(PlaybackStatus.Failed(STREAM_STOPPED_MESSAGE), player.state.value.status)
        assertTrue("the Failed overlay is an error, not a busy retry", !player.state.value.isBusy)
    }

    @Test
    fun `a window that ends after every reopen stops at the budget`() {
        // Two reopens are allowed, then the provider that ends every time is
        // given up on: the automatic reconnect must not refill the budget it
        // just spent.
        repeat(2) {
            seedCooldown(msAgo = 29_900)
            endPlayback()
            idle(100)
        }
        assertEquals(listOf(SourceEvent.INTERRUPTED, SourceEvent.INTERRUPTED), events)

        seedCooldown(msAgo = 29_900)
        endPlayback()
        idle(100)
        assertEquals(SourceEvent.FAILED, events.last())
        assertEquals(PlaybackStatus.Failed(STREAM_STOPPED_MESSAGE), player.state.value.status)
    }

    // --- harness -----------------------------------------------------------

    private fun idle(ms: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    }

    /** The shared cooldown started [msAgo] ms ago: the retry is due after the rest. */
    private fun seedCooldown(msAgo: Long) {
        setField("lastStallRecoveryMs", SystemClock.elapsedRealtime() - msAgo)
    }

    /** Delivers the state Media3 reports when a live window has been drained. */
    private fun endPlayback() {
        val listener = field("playerListener") as Player.Listener
        listener.onPlaybackStateChanged(Player.STATE_ENDED)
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
