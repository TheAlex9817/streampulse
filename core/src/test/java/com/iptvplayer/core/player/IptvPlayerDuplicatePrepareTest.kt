package com.iptvplayer.core.player

import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.AppSettings
import com.iptvplayer.core.data.prefs.TimeshiftStorage
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPausedMessageQueue

/**
 * Counts the real `prepare()` calls that reach the player, and the watchdog
 * chains left on the main looper.
 *
 * The ExoPlayer field is swapped for an [InvocationHandler] test double: it
 * counts every `prepare()` and reports a controllable playback state instead of
 * starting real playback. Nothing here sleeps: the main looper runs on
 * Robolectric's virtual clock, so a backoff, a cooldown or a watchdog interval
 * is advanced exactly, and a duplicate is a count of two, not a timing guess.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IptvPlayerDuplicatePrepareTest {

    private lateinit var player: IptvPlayer
    private lateinit var realExoPlayer: ExoPlayer
    private var prepares = 0
    private var fakePlaybackState = Player.STATE_IDLE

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
        realExoPlayer = player.exoPlayer
        setField("exoPlayer", countingPlayer())
        setField("current", playable("http://panel/live/1.ts"))
        setField(
            "attempts",
            listOf(
                PlaybackAttempt("http://panel/live/1.ts", null),
                PlaybackAttempt("http://backup/live.ts", null),
            ),
        )
        setField("attemptIndex", 0)
        // Move the virtual clock off zero: a zero recovery timestamp means
        // "never recovered", a positive one starts the cooldown.
        idle(60_000)
    }

    @After
    fun tearDown() {
        player.release()
        realExoPlayer.release()
    }

    // --- a pending backoff retry must be superseded by any new prepare ------

    @Test
    fun `manual retry supersedes a pending backoff reconnect`() {
        failRetriably()
        player.retry()
        assertEquals(1, prepares)

        idle(2_000)

        assertEquals("the backoff must not prepare the same attempt again", 1, prepares)
    }

    @Test
    fun `next source supersedes a pending backoff reconnect`() {
        failRetriably()
        player.retryNextSource()
        assertEquals(1, prepares)

        idle(2_000)

        assertEquals("the backoff must not prepare the same attempt again", 1, prepares)
    }

    @Test
    fun `an ended window supersedes a pending backoff reconnect`() {
        failRetriably()
        listener().onPlaybackStateChanged(Player.STATE_ENDED)
        assertEquals(1, prepares)

        idle(2_000)

        assertEquals("the backoff must not prepare the same attempt again", 1, prepares)
    }

    @Test
    fun `an unsuperseded backoff reconnect still retries once`() {
        failRetriably()
        idle(2_000)
        assertEquals(1, prepares)

        idle(10_000)
        assertEquals("one retry, no chain reaction", 1, prepares)
    }

    // --- the watchdog reseeds itself without forking a second chain ---------

    @Test
    fun `a watchdog recovery leaves exactly one watchdog chain`() {
        fakePlaybackState = Player.STATE_BUFFERING
        setField("bufferingSinceMs", SystemClock.elapsedRealtime() - 21_000)
        val queue = shadowOf(Looper.getMainLooper().queue) as ShadowPausedMessageQueue
        val before = queue.internalGetSize()

        (field("stallWatchdog") as Runnable).run()

        assertEquals("the stuck window is re-prepared once", 1, prepares)
        assertEquals(
            "prepare() re-posts the watchdog and the run must not add a second chain",
            1,
            queue.internalGetSize() - before,
        )
    }

    @Test
    fun `the watchdog still recovers after the cooldown`() {
        fakePlaybackState = Player.STATE_BUFFERING
        setField("bufferingSinceMs", SystemClock.elapsedRealtime() - 21_000)
        (field("stallWatchdog") as Runnable).run()
        assertEquals(1, prepares)

        // The cooldown blocks the next ticks; it expires while the chain keeps
        // ticking, and the next stuck window is re-prepared.
        idle(30_000)

        assertEquals(2, prepares)
    }

    // --- harness -----------------------------------------------------------

    private fun idle(ms: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    }

    private fun listener(): Player.Listener = field("playerListener") as Player.Listener

    private fun failRetriably() {
        listener().onPlayerError(
            PlaybackException(
                "io",
                null,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            ),
        )
    }

    /**
     * A real [ExoPlayer] stand-in: every `prepare()` is counted and the state
     * the watchdog reads is controlled here. Calls it does not need are no-ops.
     */
    private fun countingPlayer(): ExoPlayer {
        val handler = InvocationHandler { proxy, method, args ->
            when (method.name) {
                "prepare" -> {
                    prepares++
                    null
                }
                "getPlaybackState" -> fakePlaybackState
                "isPlaying" -> false
                "getCurrentPosition" -> 0L
                "getVideoSize" -> VideoSize.UNKNOWN
                "getPlayWhenReady" -> true
                "equals" -> proxy === args?.getOrNull(0)
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "CountingExoPlayer"
                else -> when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    Float::class.javaPrimitiveType -> 0f
                    Double::class.javaPrimitiveType -> 0.0
                    else -> null
                }
            }
        }
        return Proxy.newProxyInstance(
            ExoPlayer::class.java.classLoader,
            arrayOf(ExoPlayer::class.java),
            handler,
        ) as ExoPlayer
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
