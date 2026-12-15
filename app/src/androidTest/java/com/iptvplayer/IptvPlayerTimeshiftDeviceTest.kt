package com.iptvplayer

import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.AppSettings
import com.iptvplayer.core.data.prefs.TimeshiftStorage
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.player.PlaybackStatus
import com.iptvplayer.core.player.timeshift.TimeshiftSession
import java.io.File
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 5 device verification through the real [IptvPlayer]: the proxy window
 * supports seeking, zapping starts a new isolated session and two concurrent
 * players never remove each other's segments.
 */
@RunWith(AndroidJUnit4::class)
class IptvPlayerTimeshiftDeviceTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private lateinit var upstream: LocalTsServer
    private lateinit var host: LinearLayout
    private val players = ArrayList<IptvPlayer>()
    private val views = ArrayList<PlayerView>()

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val asset = instrumentation.context.assets.open("timeshift.ts").use { it.readBytes() }
        upstream = LocalTsServer(asset)
        upstream.start()
        runCatching { TimeshiftSession.reapOrphans(compose.activity.cacheDir) }
        host = LinearLayout(compose.activity)
        compose.runOnUiThread {
            compose.activity.addContentView(
                host,
                ViewGroup.LayoutParams(480, 270),
            )
        }
    }

    @After
    fun tearDown() {
        compose.runOnUiThread {
            players.forEach { it.release() }
            views.forEach { it.player = null }
            host.removeAllViews()
        }
        upstream.stop()
    }

    private fun newPlayer(): IptvPlayer {
        lateinit var created: IptvPlayer
        compose.runOnUiThread {
            created = IptvPlayer(
                context = compose.activity,
                httpClient = OkHttpClient(),
                userAgent = "StreamPulseDeviceTest",
                settings = AppSettings(
                    timeshiftEnabled = true,
                    timeshiftStorage = TimeshiftStorage.Disk,
                    timeshiftMb = 128,
                    lowLatencyMode = true,
                ),
                trustsUnknownCertificates = false,
                enableCast = false,
            )
            val view = PlayerView(compose.activity)
            view.player = created.activePlayer
            host.addView(view, LinearLayout.LayoutParams(240, 135))
            players.add(created)
            views.add(view)
        }
        return created
    }

    private fun waitUntil(timeoutMs: Long = 25_000, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            Thread.sleep(50)
        }
        return condition()
    }

    private fun directories(): Set<String> =
        TimeshiftSession.sessionsRoot(compose.activity.cacheDir)
            .listFiles()
            ?.filter { it.isDirectory }
            ?.map { it.name }
            ?.toSet()
            ?: emptySet()

    private fun play(player: IptvPlayer, path: String) {
        compose.runOnUiThread {
            player.play(upstream.url(path), StreamKind.LIVE)
        }
    }

    private fun awaitPlaying(player: IptvPlayer, label: String) {
        val ready = waitUntil {
            val status = player.state.value.status
            status == PlaybackStatus.Playing || status is PlaybackStatus.Failed || status == PlaybackStatus.Ended
        }
        assertTrue("$label never became ready: ${player.state.value.status}", ready)
        val status = player.state.value.status
        assertTrue(
            "$label failed instead of playing: ${status}",
            status == PlaybackStatus.Playing || status == PlaybackStatus.Ended,
        )
    }

    @Test
    fun seekZapAndTwoConcurrentPlayersKeepTheirSessionsSeparate() {
        val first = newPlayer()
        play(first, "/channel-one.ts")
        awaitPlaying(first, "first channel")
        assertTrue(
            "timeshift window should publish an edge",
            waitUntil(5_000) { first.state.value.timeshiftEdgeMs > 0 },
        )

        // Seek inside the proxy window.
        compose.runOnUiThread { first.activePlayer.seekTo(4_000L) }
        var seekedPosition = 0L
        assertTrue(
            "seek inside the proxy window should land near 4s, was $seekedPosition",
            waitUntil(5_000) {
                compose.runOnUiThread { seekedPosition = first.activePlayer.currentPosition }
                seekedPosition in 3_000..6_500
            },
        )

        // Zap: a new channel gets a new session/directory and the old one goes away.
        val beforeZap = directories()
        assertEquals("one player should own exactly one session", 1, beforeZap.size)
        play(first, "/channel-two.ts")
        awaitPlaying(first, "zapped channel")
        val afterZap = directories()
        assertTrue("after zap there should be one live session", waitUntil(8_000) {
            directories().size == 1 && directories() != beforeZap
        })
        assertFalse(
            "old session directory must be deleted after zap",
            File(TimeshiftSession.sessionsRoot(compose.activity.cacheDir), beforeZap.first()).exists(),
        )

        // Second concurrent player: both sessions must stay alive and distinct.
        val existing = directories()
        val second = newPlayer()
        play(second, "/channel-three.ts")
        awaitPlaying(second, "second concurrent player")
        assertTrue("two players should have two session directories", waitUntil(8_000) {
            directories().size == 2
        })
        val withSecond = directories()
        val secondDir = withSecond - existing
        assertEquals(1, secondDir.size)

        compose.runOnUiThread { first.release() }
        assertTrue("closing the first player deletes only its directory", waitUntil(8_000) {
            val now = directories()
            secondDir.all { it in now } && existing.none { it in now }
        })
        assertTrue("the second player's directory must still hold segments", File(
            File(TimeshiftSession.sessionsRoot(compose.activity.cacheDir), secondDir.first()),
            "seg_0.ts",
        ).isFile)
        assertTrue(
            "second player should still be playing after the first is closed",
            second.state.value.status == PlaybackStatus.Playing || second.state.value.status == PlaybackStatus.Ended,
        )
    }
}
