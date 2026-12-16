@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.iptvplayer

import android.content.Intent
import android.net.Uri
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.MediaSource
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.iptvplayer.core.playback.PlaybackSessionController
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.player.PlaybackStatus
import com.iptvplayer.core.player.timeshift.TimeshiftSession
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opt-in Shield stability harness (S2-S5).
 *
 * Every test is skipped unless the runner receives `-e shieldStability true`.
 * Nothing here resets app data or changes preferences; each test inserts its
 * own playlist/channels through [DeviceSupport.seedChannels], serves only the
 * local `timeshift.ts` fixture, and deletes its own playlist on teardown.
 *
 * Optional runner arguments:
 * - `shieldStabilityZaps`: zap count for S3 (default 1000).
 * - `shieldStabilityHours`: continuous hours for S4 (default 3).
 * - `shieldStabilityCheckSeconds`: memory/stall sample interval (default 60).
 *
 * First-frame latency comes from AnalyticsListener event provenance: the
 * rendered event must match the exact media period/window bound by the target's
 * transition after the request, and its event/callback timestamps must be after
 * that request and transition. Unknown targets and unbound periods fail closed.
 * For proxy playback the loopback playlist is correlated through the player's
 * active timeshift source upstream URL.
 */
@RunWith(AndroidJUnit4::class)
class ShieldStabilityDeviceTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var fixture: ByteArray
    private var initialized = false
    private val playlistIds = ArrayList<Long>()
    private var upstream: LocalTsServer? = null
    private var toggleServer: ToggleTsServer? = null
    private var scenario: ActivityScenario<MainActivity>? = null

    private val session get() = DeviceSupport.session()

    @Before
    fun setUp() {
        assumeTrue(
            "Shield stability tests are opt-in; pass -e shieldStability true",
            ShieldOptIn.enabled(),
        )
        initialized = true
        DeviceSupport.stopSessionAndClearHandle()
        fixture = InstrumentationRegistry.getInstrumentation().context.assets
            .open("timeshift.ts")
            .use { it.readBytes() }
    }

    @After
    fun tearDown() {
        if (!initialized) return
        val failures = ArrayList<String>()
        try {
            DeviceSupport.stopSessionAndClearHandle()
        } catch (t: Throwable) {
            failures.add("stop session: ${t.message ?: t::class.java.simpleName}")
        }
        val activeScenario = scenario
        scenario = null
        try {
            activeScenario?.close()
        } catch (t: Throwable) {
            failures.add("close scenario: ${t.message ?: t::class.java.simpleName}")
        }
        try {
            upstream?.stop()
        } catch (t: Throwable) {
            failures.add("stop local server: ${t.message ?: t::class.java.simpleName}")
        }
        upstream = null
        val stopToggle = toggleServer
        toggleServer = null
        try {
            stopToggle?.stop()
        } catch (t: Throwable) {
            failures.add("stop toggle server: ${t.message ?: t::class.java.simpleName}")
        }
        val aliveWorkers = runCatching { stopToggle?.aliveThreadCount() ?: 0 }.getOrDefault(0)
        if (aliveWorkers > 0) {
            failures.add("toggle server left $aliveWorkers worker thread(s) alive")
        }
        val ids = playlistIds.toList()
        playlistIds.clear()
        ids.forEach { id ->
            try {
                DeviceSupport.deletePlaylist(id)
                val remaining = runBlocking { DeviceSupport.database().playlistDao().byId(id) }
                if (remaining != null) failures.add("playlist $id still exists after delete")
            } catch (t: Throwable) {
                failures.add("delete playlist $id: ${t.message ?: t::class.java.simpleName}")
            }
        }
        if (failures.isNotEmpty()) {
            throw AssertionError("Shield stability teardown failed: ${failures.joinToString("; ")}")
        }
    }

    @Test
    fun firstRenderedFrameLatencyIgnoresReadinessAndStaleCallbacks() {
        val server = LocalTsServer(fixture, continuous = true).also {
            upstream = it
            it.start()
        }
        val (playlistId, channels) = DeviceSupport.seedChannels(3) { index ->
            server.url("/latency-${index + 1}.ts")
        }
        playlistIds.add(playlistId)

        launchPlayerRoute(channels[0].id)
        awaitPlayerRoute(channels[0].id)
        val player = session.player.value!!
        val observer = PlaybackObserver(session).also { it.attach(player) }
        DeviceSupport.awaitOrFail("initial channel never started playing", 20_000) {
            session.transport.value.isPlaying && session.player.value === player
        }

        // Arm a measurement for channel B, then re-render channel A. The
        // callback belongs to A and must not satisfy B's pending measurement.
        val renderedBefore = observer.snapshot().renderedFirstFrames
        val staleToken = DeviceSupport.onMainResult {
            val token = observer.begin(channels[1].id, channels[1].streamUrl)
            session.retry()
            token
        }
        DeviceSupport.awaitOrFail("retry of current channel did not render a frame", 20_000) {
            observer.snapshot().renderedFirstFrames > renderedBefore
        }
        assertFalse(
            "a re-render of the current channel completed another stream's measurement",
            observer.isCompleted(staleToken),
        )
        observer.cancel(staleToken)

        val latencies = ArrayList<Long>()
        for (index in listOf(1, 2, 0)) {
            val target = channels[index]
            val before = observer.snapshot()
            val token = DeviceSupport.onMainResult {
                val armed = observer.begin(target.id, target.streamUrl)
                session.zapTo(target)
                armed
            }
            val latency = observer.awaitLatency(token, 25_000)
            assertNotNull("no rendered first frame for ${target.displayName}", latency)
            assertEquals("stream target changed during measurement", target.id, session.stream.value?.id)
            assertTrue("rendered latency must be non-negative, was $latency", latency!! >= 0L)
            latencies.add(latency)
            val after = observer.snapshot()
            assertTrue(
                "render callback was not observed for ${target.displayName}",
                after.renderedFirstFrames > before.renderedFirstFrames || observer.isCompleted(token),
            )
            Log.i(
                SHIELD_TAG,
                "FIRST_FRAME stream=${target.displayName} renderedLatencyMs=$latency " +
                    "readyEvents=${after.readyEvents - before.readyEvents} " +
                    "mediaTransitions=${after.transitions - before.transitions}",
            )
        }
        Log.i(SHIELD_TAG, "FIRST_FRAME summary renderedLatencyMs=$latencies observer=${observer.snapshot()}")
    }

    @Test
    fun thousandZapStressSeparatesControlPathFromActualPlayback() {
        val requestedZaps = ShieldOptIn.zaps()
        val server = LocalTsServer(fixture, continuous = true).also {
            upstream = it
            it.start()
        }
        val (playlistId, channels) = DeviceSupport.seedChannels(8) { index ->
            server.url("/zap-${index + 1}.ts")
        }
        playlistIds.add(playlistId)

        launchPlayerRoute(channels[0].id)
        awaitPlayerRoute(channels[0].id)
        DeviceSupport.awaitOrFail("session did not load its zap list", 20_000) {
            session.channelList.value.size >= channels.size
        }
        val player = session.player.value!!
        val observer = PlaybackObserver(session).also { it.attach(player) }
        DeviceSupport.awaitOrFail("initial channel never started playing", 20_000) {
            session.transport.value.isPlaying
        }

        val zapList = session.channelList.value
        assertTrue("zap list is too small", zapList.size >= 2)
        var expectedIndex = zapList.indexOfFirst { it.id == channels[0].id }
        assertTrue("initial channel missing from zap list", expectedIndex >= 0)

        val startedAt = SystemClock.elapsedRealtime()
        var controlPathMatched = 0
        var finalToken = 0L
        val renderedBeforeStress = observer.snapshot().renderedFirstFrames
        for (step in 1..requestedZaps) {
            val nextIndex = (expectedIndex + 1) % zapList.size
            val expected = zapList[nextIndex]
            if (step == requestedZaps) {
                finalToken = DeviceSupport.onMainResult {
                    val token = observer.begin(expected.id, expected.streamUrl)
                    session.next()
                    token
                }
            } else {
                DeviceSupport.onMain { session.next() }
            }
            val published = DeviceSupport.await(20_000) {
                session.stream.value?.id == expected.id
            }
            assertTrue(
                "zap $step did not publish ${expected.displayName} on the control path",
                published,
            )
            controlPathMatched++
            expectedIndex = nextIndex
        }
        val controlPathElapsedMs = SystemClock.elapsedRealtime() - startedAt
        val finalLatency = observer.awaitLatency(finalToken, 30_000)
        assertNotNull("final channel after stress never rendered a first frame", finalLatency)
        assertEquals("final stream after stress", zapList[expectedIndex].id, session.stream.value?.id)

        val snapshot = observer.snapshot()
        val renderedDuringStress = snapshot.renderedFirstFrames - renderedBeforeStress
        Log.i(
            SHIELD_TAG,
            "ZAP_STRESS requested=$requestedZaps controlPathPublished=$controlPathMatched " +
                "controlPathElapsedMs=$controlPathElapsedMs actualPlaybackTransitions=${snapshot.transitions} " +
                "actualPlaybackRenderedFirstFrames=$renderedDuringStress " +
                "finalRenderedLatencyMs=$finalLatency finalErrors=${snapshot.errors}",
        )
        assertEquals("all control-path zap requests must publish their target", requestedZaps, controlPathMatched)
        assertTrue("final channel must render its first frame", finalLatency!! >= 0L)
    }

    @Test
    fun continuousPlaybackRunsPeriodicMemoryAndStallChecks() {
        val durationMs = (ShieldOptIn.continuousHours() * 3_600_000.0).toLong()
        val checkIntervalMs = ShieldOptIn.checkIntervalSeconds() * 1000L
        val server = LocalTsServer(fixture, continuous = true).also {
            upstream = it
            it.start()
        }
        val (playlistId, channels) = DeviceSupport.seedChannels(1) { index ->
            server.url("/continuous-${index + 1}.ts")
        }
        playlistIds.add(playlistId)

        launchPlayerRoute(channels[0].id)
        awaitPlayerRoute(channels[0].id)
        val player = session.player.value!!
        val observer = PlaybackObserver(session).also { it.attach(player) }
        DeviceSupport.awaitOrFail("continuous channel never rendered video frames", 30_000) {
            session.transport.value.isPlaying &&
                session.stream.value?.id == channels[0].id &&
                (renderedVideoFrames(player) ?: 0L) > 0L
        }

        val baselinePssKb = appPssKb()
        var peakPssKb = baselinePssKb
        var previousPositionMs = session.position.value
        var previousRenderedFrames = renderedVideoFrames(player)
            ?: error("video decoder counters unavailable after startup")
        var checks = 0
        val startedAt = SystemClock.elapsedRealtime()
        while (true) {
            val elapsedMs = SystemClock.elapsedRealtime() - startedAt
            val remainingMs = durationMs - elapsedMs
            if (remainingMs <= 0L) break
            Thread.sleep(minOf(checkIntervalMs, remainingMs))
            val checkElapsedMs = SystemClock.elapsedRealtime() - startedAt
            var positionNow = session.position.value
            var advanced = positionNow > previousPositionMs
            if (!advanced) {
                advanced = DeviceSupport.await(10_000) {
                    session.position.value > previousPositionMs ||
                        session.transport.value.status is PlaybackStatus.Failed ||
                        session.transport.value.status == PlaybackStatus.Ended
                }
                positionNow = session.position.value
            }
            val renderedFrames = renderedVideoFrames(player)
            val snapshot = observer.snapshot()
            val failure = if (renderedFrames == null) {
                "video decoder counters unavailable"
            } else {
                ContinuousHealth.failure(
                    status = session.transport.value.status,
                    streamId = session.stream.value?.id,
                    expectedStreamId = channels[0].id,
                    playerSame = session.player.value === player,
                    positionMs = positionNow,
                    previousPositionMs = previousPositionMs,
                    positionAdvanced = advanced,
                    renderedFrames = renderedFrames,
                    previousRenderedFrames = previousRenderedFrames,
                    errors = snapshot.errors,
                    lastError = snapshot.lastError,
                )
            }
            val pssKb = appPssKb()
            peakPssKb = maxOf(peakPssKb, pssKb)
            Log.i(
                SHIELD_TAG,
                "CONTINUOUS elapsedMs=$checkElapsedMs pssKb=$pssKb baselinePssKb=$baselinePssKb " +
                    "peakPssKb=$peakPssKb status=${session.transport.value.status} " +
                    "positionMs=$positionNow renderedFrames=${renderedFrames ?: -1L} " +
                    "renderedFrameDelta=${(renderedFrames ?: previousRenderedFrames) - previousRenderedFrames} " +
                    "readyEvents=${snapshot.readyEvents} errors=${snapshot.errors} " +
                    "droppedFrames=${session.stats.value.droppedFrames}",
            )
            if (failure != null) {
                fail("continuous playback failed at ${checkElapsedMs}ms: $failure")
            }
            previousPositionMs = positionNow
            previousRenderedFrames = renderedFrames!!
            checks++
        }
        val finalPssKb = appPssKb()
        peakPssKb = maxOf(peakPssKb, finalPssKb)
        val growthKb = peakPssKb - baselinePssKb
        Log.i(
            SHIELD_TAG,
            "CONTINUOUS summary durationMs=$durationMs checks=$checks baselinePssKb=$baselinePssKb " +
                "finalPssKb=$finalPssKb peakPssKb=$peakPssKb growthKb=$growthKb",
        )
        assertTrue("continuous playback ran no periodic checks", checks > 0)
        assertTrue(
            "process memory grew by ${growthKb}KB over continuous playback " +
                "(limit ${MAX_PSS_GROWTH_KB}KB)",
            growthKb <= MAX_PSS_GROWTH_KB,
        )
    }

    @Test
    fun navigationMemoryAndControlledRecoveryOnLocalFixture() {
        val toggle = ToggleTsServer(fixture, initialHealthy = true).also {
            toggleServer = it
            it.start()
        }
        val (playlistId, channels) = DeviceSupport.seedChannels(2) { index ->
            if (index == 0) toggle.url("/nav.ts") else toggle.url("/recovery.m3u8")
        }
        playlistIds.add(playlistId)
        val memoryBeforeKb = appPssKb()

        // Navigation: enter the player through the deep link, leave through the
        // player Back control and reach Settings without touching stored data.
        launchPlayerRoute(channels[0].id)
        awaitPlayerRoute(channels[0].id)
        awaitPlayerOverlay()
        compose.onAllNodesWithContentDescription("Back").onFirst().performClick()
        DeviceSupport.awaitOrFail("leaving the player did not stop the session", 15_000) {
            session.stream.value == null && session.player.value == null
        }
        compose.waitUntil(timeoutMillis = 15_000) {
            runCatching {
                compose.onAllNodesWithText("Search").fetchSemanticsNodes().isNotEmpty() ||
                    compose.onAllNodesWithText("Guide").fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
        }
        compose.onAllNodesWithContentDescription("Settings").onFirst().performClick()
        compose.waitUntil(timeoutMillis = 15_000) {
            runCatching {
                compose.onAllNodesWithText("Profiles").fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
        }
        val memoryAfterNavigationKb = appPssKb()
        Log.i(
            SHIELD_TAG,
            "NAVIGATION playerExitStoppedSession=true shellAfterExit=true settingsReached=true " +
                "pssBeforeKb=$memoryBeforeKb pssAfterNavigationKb=$memoryAfterNavigationKb",
        )

        val activeScenario = scenario
        scenario = null
        activeScenario?.close()
        DeviceSupport.stopSessionAndClearHandle()

        // Controlled failure on the local fixture, then recovery through the
        // public retry command once the fixture is healthy again.
        toggle.healthy = false
        val failuresBefore = toggle.failedRequests
        launchPlayerRoute(channels[1].id)
        awaitPlayerRoute(channels[1].id)
        val player = session.player.value!!
        val observer = PlaybackObserver(session).also { it.attach(player) }
        val failed = DeviceSupport.await(30_000) {
            session.transport.value.status is PlaybackStatus.Failed
        }
        val failedStatus = session.transport.value.status
        assertTrue("unhealthy local fixture did not reach Failed: $failedStatus", failed)
        assertTrue("failure request did not reach the local fixture", toggle.failedRequests > failuresBefore)
        val memoryAtFailureKb = appPssKb()

        toggle.healthy = true
        val healthyBefore = toggle.healthyRequests
        val token = DeviceSupport.onMainResult {
            val armed = observer.begin(channels[1].id, channels[1].streamUrl)
            session.retry()
            armed
        }
        val recoveryLatency = observer.awaitLatency(token, 30_000)
        assertNotNull("recovery did not render a first video frame", recoveryLatency)
        assertEquals("recovery changed the stream target", channels[1].id, session.stream.value?.id)
        assertTrue(
            "recovery did not reach playing",
            DeviceSupport.await(15_000) { session.transport.value.isPlaying },
        )
        assertTrue("recovery did not fetch the healthy fixture", toggle.healthyRequests > healthyBefore)
        val memoryAfterRecoveryKb = appPssKb()
        val snapshot = observer.snapshot()
        Log.i(
            SHIELD_TAG,
            "RECOVERY failedStatus=$failedStatus recoveryRenderedLatencyMs=$recoveryLatency " +
                "healthyRequestsAfterFlip=${toggle.healthyRequests - healthyBefore} " +
                "renderedFirstFrames=${snapshot.renderedFirstFrames} errors=${snapshot.errors} " +
                "pssKb=$memoryAtFailureKb->$memoryAfterRecoveryKb",
        )
        assertTrue("memory sample after recovery must be positive", memoryAfterRecoveryKb > 0L)
        assertTrue(
            "process memory grew by ${memoryAfterRecoveryKb - memoryBeforeKb}KB during navigation/recovery " +
                "(limit ${MAX_PSS_GROWTH_KB}KB)",
            memoryAfterRecoveryKb - memoryBeforeKb <= MAX_PSS_GROWTH_KB,
        )
    }

    @Test
    fun regressionDelayedAFrameAfterBTransitionDoesNotCompleteB() {
        val periodA = MediaSource.MediaPeriodId("period-a", 1L)
        val periodB = MediaSource.MediaPeriodId("period-b", 2L)
        val gate = FirstFrameGate()
        gate.arm(1_000L)
        assertTrue(
            gate.onTargetTransition(
                FirstFrameGate.Transition(0, periodB, 1_100L, 1_100L),
            ),
        )
        assertFalse(
            "delayed A frame wrongly completed B",
            gate.onRenderedFirstFrame(
                FirstFrameGate.Rendered(
                    eventWindowIndex = 0,
                    currentWindowIndex = 0,
                    eventMediaPeriodId = periodA,
                    currentMediaPeriodId = periodB,
                    eventMediaItemMatchesTarget = true,
                    currentMediaItemMatchesTarget = true,
                    renderTimeMs = 1_180L,
                    observedAtMs = 1_300L,
                ),
            ),
        )
        assertFalse("stale callback must not complete B", gate.isCompleted())
        assertTrue(
            "valid B frame must complete B using renderTimeMs",
            gate.onRenderedFirstFrame(
                FirstFrameGate.Rendered(
                    eventWindowIndex = 0,
                    currentWindowIndex = 0,
                    eventMediaPeriodId = periodB,
                    currentMediaPeriodId = periodB,
                    eventMediaItemMatchesTarget = true,
                    currentMediaItemMatchesTarget = true,
                    renderTimeMs = 1_250L,
                    observedAtMs = 1_400L,
                ),
            ),
        )
        assertTrue(gate.isCompleted())
        assertEquals(250L, gate.resultLatencyMs())

        val unknown = FirstFrameGate()
        unknown.arm(1_000L)
        assertFalse(
            "unknown provenance must fail closed",
            unknown.onRenderedFirstFrame(
                FirstFrameGate.Rendered(0, 0, periodB, periodB, true, true, 1_100L, 1_200L),
            ),
        )
        assertFalse("unknown provenance must not complete", unknown.isCompleted())
    }

    @Test
    fun regressionMissingPeriodAtTransitionStillValidatesAtRender() {
        val periodA = MediaSource.MediaPeriodId("period-a", 1L)
        val periodB = MediaSource.MediaPeriodId("period-b", 2L)
        val gate = FirstFrameGate()
        gate.arm(2_000L)
        assertTrue(
            "transition without a period yet must be allowed for exact target",
            gate.onTargetTransition(FirstFrameGate.Transition(0, null, 2_050L, 2_050L)),
        )
        assertFalse(
            "render without event/current periods must fail closed",
            gate.onRenderedFirstFrame(
                FirstFrameGate.Rendered(0, 0, null, null, true, true, 2_200L, 2_300L),
            ),
        )
        assertFalse(
            "render whose timelines do not both match the target must fail closed",
            gate.onRenderedFirstFrame(
                FirstFrameGate.Rendered(0, 0, periodB, periodB, true, false, 2_200L, 2_300L),
            ),
        )
        assertFalse(
            "render with mismatched event/current periods must fail closed",
            gate.onRenderedFirstFrame(
                FirstFrameGate.Rendered(0, 0, periodA, periodB, true, true, 2_200L, 2_300L),
            ),
        )
        assertTrue(
            "render with matching target items and periods must complete",
            gate.onRenderedFirstFrame(
                FirstFrameGate.Rendered(0, 0, periodB, periodB, true, true, 2_300L, 2_500L),
            ),
        )
        assertTrue(gate.isCompleted())
        assertEquals(300L, gate.resultLatencyMs())
    }

    @Test
    fun regressionFrozenVideoWithProgressingAudioFailsHealthCheck() {
        val frozen = ContinuousHealth.failure(
            status = PlaybackStatus.Playing,
            streamId = 7L,
            expectedStreamId = 7L,
            playerSame = true,
            positionMs = 61_000L,
            previousPositionMs = 1_000L,
            positionAdvanced = true,
            renderedFrames = 500L,
            previousRenderedFrames = 500L,
            errors = 0,
            lastError = null,
        )
        assertNotNull("frozen video must fail even when audio position advances", frozen)
        assertTrue(frozen!!.contains("rendered frame", ignoreCase = true))

        val healthy = ContinuousHealth.failure(
            status = PlaybackStatus.Playing,
            streamId = 7L,
            expectedStreamId = 7L,
            playerSame = true,
            positionMs = 121_000L,
            previousPositionMs = 61_000L,
            positionAdvanced = true,
            renderedFrames = 1_500L,
            previousRenderedFrames = 500L,
            errors = 0,
            lastError = null,
        )
        assertNull("healthy video progress must pass", healthy)
    }

    @Test
    fun regressionToggleServerStopWithStalledPreheaderConnection() {
        val server = ToggleTsServer(fixture, initialHealthy = true)
        try {
            server.start()
            val stalled = Socket("127.0.0.1", server.port)
            try {
                stalled.getOutputStream().write(
                    "GET / HTTP/1.1\r\nHost: localhost\r\n".toByteArray(),
                )
                stalled.getOutputStream().flush()
                assertTrue(
                    "server did not accept and serve the stalled connection",
                    DeviceSupport.await(5_000) {
                        server.acceptedConnections > 0 && server.aliveThreadCount() >= 2
                    },
                )
                val stopStartedAt = SystemClock.elapsedRealtime()
                server.stop()
                val stopElapsedMs = SystemClock.elapsedRealtime() - stopStartedAt
                assertEquals(
                    "server stop left threads alive",
                    0,
                    server.aliveThreadCount(),
                )
                assertTrue("server stop took too long: ${stopElapsedMs}ms", stopElapsedMs < 10_000L)
            } finally {
                runCatching { stalled.close() }
            }
        } finally {
            server.stop()
        }
    }

    private fun launchPlayerRoute(streamId: Long) {
        val context = DeviceSupport.targetContext()
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("iptvplayer://play/$streamId")).apply {
            setClass(context, MainActivity::class.java)
        }
        scenario = ActivityScenario.launch(intent)
    }

    private fun awaitPlayerRoute(streamId: Long) {
        compose.waitUntil(timeoutMillis = 20_000) {
            session.stream.value?.id == streamId && session.player.value != null
        }
    }

    private fun awaitPlayerOverlay() {
        DeviceSupport.onMain { session.pause() }
        compose.waitUntil(timeoutMillis = 15_000) {
            runCatching {
                compose.onAllNodesWithContentDescription("Back").fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
        }
    }

    private fun appPssKb(): Long {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        return info.totalPss.toLong()
    }

    /**
     * Reads ExoPlayer's rendered video output count on the application main
     * thread via DeviceSupport.onMainResult, deliberately outside any observer
     * lock so a main-thread callback waiting on that lock cannot deadlock.
     */
    private fun renderedVideoFrames(player: IptvPlayer): Long? =
        DeviceSupport.onMainResult {
            val counters = player.exoPlayer.videoDecoderCounters ?: return@onMainResult null
            counters.ensureUpdated()
            counters.renderedOutputBufferCount.toLong()
        }

    private class PlaybackObserver(
        private val session: PlaybackSessionController,
    ) {
        private data class Pending(
            val token: Long,
            val streamId: Long,
            val streamUrl: String,
            val player: IptvPlayer,
            val gate: FirstFrameGate,
        )

        data class Snapshot(
            val transitions: Int,
            val renderedFirstFrames: Int,
            val readyEvents: Int,
            val errors: Int,
            val lastError: String?,
        )

        private val lock = Any()
        private var pending: Pending? = null
        private var nextToken = 0L
        private var transitions = 0
        private var renderedFirstFrames = 0
        private var readyEvents = 0
        private var errors = 0
        private var lastError: String? = null
        private var attached: IptvPlayer? = null

        private val analyticsListener = object : AnalyticsListener {
            override fun onMediaItemTransition(
                eventTime: AnalyticsListener.EventTime,
                mediaItem: MediaItem?,
                reason: Int,
            ) {
                synchronized(lock) {
                    transitions++
                    val armed = pending ?: return
                    if (armed.gate.isCompleted()) return
                    if (attached !== armed.player) return
                    if (session.player.value !== armed.player) return
                    if (session.stream.value?.id != armed.streamId) return
                    // A transition may precede its media period; accept it only
                    // when the target URI matches exactly (direct or proxy).
                    if (!matchesTarget(armed, mediaItem)) return
                    armed.gate.onTargetTransition(
                        FirstFrameGate.Transition(
                            windowIndex = eventTime.windowIndex,
                            mediaPeriodId = eventTime.mediaPeriodId,
                            realtimeMs = eventTime.realtimeMs,
                            observedAtMs = SystemClock.elapsedRealtime(),
                        ),
                    )
                }
            }

            override fun onRenderedFirstFrame(
                eventTime: AnalyticsListener.EventTime,
                output: Any,
                renderTimeMs: Long,
            ) {
                synchronized(lock) {
                    renderedFirstFrames++
                    val armed = pending ?: return
                    if (armed.gate.isCompleted()) return
                    if (attached !== armed.player) return
                    if (session.player.value !== armed.player) return
                    if (session.stream.value?.id != armed.streamId) return
                    val eventWindow = resolveWindow(eventTime.timeline, eventTime.windowIndex) ?: return
                    val currentWindow = resolveWindow(
                        eventTime.currentTimeline,
                        eventTime.currentWindowIndex,
                    ) ?: return
                    armed.gate.onRenderedFirstFrame(
                        FirstFrameGate.Rendered(
                            eventWindowIndex = eventTime.windowIndex,
                            currentWindowIndex = eventTime.currentWindowIndex,
                            eventMediaPeriodId = eventTime.mediaPeriodId,
                            currentMediaPeriodId = eventTime.currentMediaPeriodId,
                            eventMediaItemMatchesTarget = matchesTarget(armed, eventWindow.mediaItem),
                            currentMediaItemMatchesTarget = matchesTarget(armed, currentWindow.mediaItem),
                            renderTimeMs = renderTimeMs,
                            observedAtMs = SystemClock.elapsedRealtime(),
                        ),
                    )
                }
            }
        }

        private val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    synchronized(lock) { readyEvents++ }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                synchronized(lock) {
                    errors++
                    lastError = "${error.errorCode}: ${error.message}"
                }
            }
        }

        fun attach(player: IptvPlayer) {
            DeviceSupport.onMain {
                synchronized(lock) {
                    if (attached === player) return@synchronized
                    check(session.player.value === player) {
                        "observer can only attach to the active session player"
                    }
                    attached = player
                    player.exoPlayer.addListener(listener)
                    player.exoPlayer.addAnalyticsListener(analyticsListener)
                }
            }
        }

        fun begin(streamId: Long, streamUrl: String): Long = synchronized(lock) {
            val player = checkNotNull(session.player.value) { "player is not attached yet" }
            check(attached === player) { "observer is not attached to the session player" }
            val token = ++nextToken
            val gate = FirstFrameGate().apply { arm(SystemClock.elapsedRealtime()) }
            pending = Pending(token, streamId, streamUrl, player, gate)
            token
        }

        fun cancel(token: Long) = synchronized(lock) {
            if (pending?.token == token) pending = null
        }

        fun isCompleted(token: Long): Boolean = synchronized(lock) {
            pending?.takeIf { it.token == token }?.gate?.isCompleted() == true
        }

        fun awaitLatency(token: Long, timeoutMs: Long): Long? {
            val deadline = SystemClock.elapsedRealtime() + timeoutMs
            while (SystemClock.elapsedRealtime() < deadline) {
                val value = synchronized(lock) {
                    pending?.takeIf { it.token == token }?.gate?.resultLatencyMs()
                }
                if (value != null) return value
                Thread.sleep(10)
            }
            return synchronized(lock) {
                pending?.takeIf { it.token == token }?.gate?.resultLatencyMs()
            }
        }

        fun snapshot(): Snapshot = synchronized(lock) {
            Snapshot(
                transitions = transitions,
                renderedFirstFrames = renderedFirstFrames,
                readyEvents = readyEvents,
                errors = errors,
                lastError = lastError,
            )
        }

        private fun resolveWindow(timeline: Timeline, windowIndex: Int): Timeline.Window? {
            if (timeline.isEmpty || windowIndex !in 0 until timeline.windowCount) return null
            return timeline.getWindow(windowIndex, Timeline.Window())
        }

        private fun matchesTarget(armed: Pending, mediaItem: MediaItem?): Boolean {
            val uri = mediaItem?.localConfiguration?.uri?.toString() ?: return false
            val currentUrl = runCatching {
                armed.player.privateField<Any>("current").privateField<String>("url")
            }.getOrNull() ?: return false
            if (currentUrl != armed.streamUrl) return false
            if (uri == armed.streamUrl) return true
            // Loopback proxy: correlate the exact proxy playlist with its
            // upstream target through the player's active timeshift session.
            val timeshift = runCatching {
                armed.player.privateField<TimeshiftSession?>("timeshift")
            }.getOrNull() ?: return false
            val source = runCatching { timeshift.source() }.getOrNull() ?: return false
            return source.playlistUrl == uri && source.upstreamUrl == armed.streamUrl
        }
    }

    private class ToggleTsServer(
        private val body: ByteArray,
        initialHealthy: Boolean,
    ) {
        @Volatile var healthy: Boolean = initialHealthy
        private val total = AtomicInteger()
        private val failed = AtomicInteger()
        private val healthyServed = AtomicInteger()
        private val accepted = AtomicInteger()
        private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        private val stateLock = Any()
        private val clients = HashSet<Socket>()
        private val workers = HashSet<Thread>()
        private var acceptThread: Thread? = null
        @Volatile private var running = false

        val port: Int get() = socket.localPort
        val totalRequests: Int get() = total.get()
        val failedRequests: Int get() = failed.get()
        val healthyRequests: Int get() = healthyServed.get()
        val acceptedConnections: Int get() = accepted.get()

        fun url(path: String = "/live.ts"): String = "http://127.0.0.1:$port$path"

        fun start() {
            val accept = thread(start = false, isDaemon = true, name = "shield-toggle-ts-accept") {
                acceptLoop()
            }
            synchronized(stateLock) {
                running = true
                acceptThread = accept
            }
            accept.start()
        }

        fun aliveThreadCount(): Int = synchronized(stateLock) {
            listOfNotNull(acceptThread).count { it.isAlive } + workers.count { it.isAlive }
        }

        fun stop() {
            val openClients: List<Socket>
            val threads: List<Thread>
            synchronized(stateLock) {
                running = false
                openClients = clients.toList()
                threads = listOfNotNull(acceptThread) + workers.toList()
            }
            runCatching { socket.close() }
            openClients.forEach { runCatching { it.close() } }
            val deadline = SystemClock.elapsedRealtime() + STOP_JOIN_MS
            threads.forEach { worker ->
                if (worker !== Thread.currentThread()) {
                    val remaining = deadline - SystemClock.elapsedRealtime()
                    if (remaining > 0L) runCatching { worker.join(remaining) }
                }
            }
            synchronized(stateLock) { clients.clear() }
        }

        private fun acceptLoop() {
            while (running && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                accepted.incrementAndGet()
                runCatching { client.soTimeout = CLIENT_HEADER_TIMEOUT_MS }
                synchronized(stateLock) {
                    if (!running) {
                        runCatching { client.close() }
                        return
                    }
                    clients.add(client)
                    val worker = thread(
                        start = false,
                        isDaemon = true,
                        name = "shield-toggle-ts-serve",
                    ) { serve(client) }
                    workers.add(worker)
                    worker.start()
                }
            }
        }

        private fun serve(client: Socket) {
            try {
                runCatching {
                    client.use { connection ->
                        val input = connection.getInputStream().bufferedReader()
                        val requestLine = input.readLine().orEmpty()
                        while (true) {
                            val line = input.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val out = connection.getOutputStream()
                        total.incrementAndGet()
                        if (!requestLine.startsWith("GET ")) {
                            out.write(
                                ("HTTP/1.1 405 Method Not Allowed\r\nContent-Length: 0\r\n" +
                                    "Connection: close\r\n\r\n").toByteArray(),
                            )
                            out.flush()
                            return@use
                        }
                        if (!healthy) {
                            failed.incrementAndGet()
                            out.write(
                                ("HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\n" +
                                    "Connection: close\r\n\r\n").toByteArray(),
                            )
                            out.flush()
                            return@use
                        }
                        healthyServed.incrementAndGet()
                        out.write(
                            ("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\n" +
                                "Connection: close\r\n\r\n").toByteArray(),
                        )
                        out.flush()
                        while (running && healthy && !connection.isClosed) {
                            out.write(body)
                            out.flush()
                            runCatching { Thread.sleep(20) }
                        }
                    }
                }
            } finally {
                synchronized(stateLock) {
                    clients.remove(client)
                    workers.remove(Thread.currentThread())
                }
            }
        }

        private companion object {
            const val STOP_JOIN_MS = 3_000L
            const val CLIENT_HEADER_TIMEOUT_MS = 1_500
        }
    }

    private companion object {
        const val SHIELD_TAG = "ShieldStability"
        /** Ceiling for app PSS growth over multi-hour local playback. */
        const val MAX_PSS_GROWTH_KB = 128L * 1024L
    }
}

/**
 * Fail-closed first-frame attribution: only a render for the exact media period
 * and window bound by a target transition after the request can complete it.
 */
private class FirstFrameGate {
    data class Transition(
        val windowIndex: Int,
        val mediaPeriodId: MediaSource.MediaPeriodId?,
        val realtimeMs: Long,
        val observedAtMs: Long,
    )

    data class Rendered(
        val eventWindowIndex: Int,
        val currentWindowIndex: Int,
        val eventMediaPeriodId: MediaSource.MediaPeriodId?,
        val currentMediaPeriodId: MediaSource.MediaPeriodId?,
        val eventMediaItemMatchesTarget: Boolean,
        val currentMediaItemMatchesTarget: Boolean,
        val renderTimeMs: Long,
        val observedAtMs: Long,
    )

    private data class Provenance(
        val windowIndex: Int,
        val mediaPeriodId: MediaSource.MediaPeriodId?,
        val transitionRealtimeMs: Long,
        val transitionObservedAtMs: Long,
    )

    private var requestedAtMs: Long? = null
    private var provenance: Provenance? = null
    private var completed = false
    private var latencyMs = -1L

    fun arm(requestedAtMs: Long) {
        this.requestedAtMs = requestedAtMs
        provenance = null
        completed = false
        latencyMs = -1L
    }

    fun cancel() {
        requestedAtMs = null
        provenance = null
        completed = false
    }

    fun onTargetTransition(transition: Transition): Boolean {
        val request = requestedAtMs ?: return false
        if (completed) return false
        if (transition.windowIndex < 0) return false
        if (transition.realtimeMs < request) return false
        if (transition.observedAtMs < request) return false
        // A transition may not have its media period yet; accept it and
        // validate the event/current periods at the rendered first frame.
        provenance = Provenance(
            windowIndex = transition.windowIndex,
            mediaPeriodId = transition.mediaPeriodId,
            transitionRealtimeMs = transition.realtimeMs,
            transitionObservedAtMs = transition.observedAtMs,
        )
        return true
    }

    fun onRenderedFirstFrame(rendered: Rendered): Boolean {
        val request = requestedAtMs ?: return false
        if (completed) return false
        val expected = provenance ?: return false
        if (!rendered.eventMediaItemMatchesTarget || !rendered.currentMediaItemMatchesTarget) return false
        val eventPeriod = rendered.eventMediaPeriodId ?: return false
        val currentPeriod = rendered.currentMediaPeriodId ?: return false
        if (eventPeriod != currentPeriod) return false
        expected.mediaPeriodId?.let { if (eventPeriod != it) return false }
        if (rendered.eventWindowIndex != rendered.currentWindowIndex) return false
        if (rendered.eventWindowIndex != expected.windowIndex) return false
        if (rendered.renderTimeMs <= 0L) return false
        if (rendered.renderTimeMs < maxOf(request, expected.transitionRealtimeMs)) return false
        if (rendered.observedAtMs < expected.transitionObservedAtMs) return false
        if (rendered.renderTimeMs > rendered.observedAtMs) return false
        completed = true
        latencyMs = (rendered.renderTimeMs - request).coerceAtLeast(0L)
        return true
    }

    fun isCompleted(): Boolean = completed
    fun resultLatencyMs(): Long? = if (completed) latencyMs else null
}

/** Periodic continuous-playback health rules shared by S4 and its regression probe. */
private object ContinuousHealth {
    fun failure(
        status: PlaybackStatus,
        streamId: Long?,
        expectedStreamId: Long,
        playerSame: Boolean,
        positionMs: Long,
        previousPositionMs: Long,
        positionAdvanced: Boolean,
        renderedFrames: Long,
        previousRenderedFrames: Long,
        errors: Int,
        lastError: String?,
    ): String? {
        if (status is PlaybackStatus.Failed) return "status=$status error=$lastError"
        if (status == PlaybackStatus.Ended) return "playback ended"
        if (streamId != expectedStreamId) return "stream switched from $expectedStreamId to $streamId"
        if (!playerSame) return "session player was replaced"
        if (errors != 0) return "player reported $errors error(s): $lastError"
        if (renderedFrames <= previousRenderedFrames) {
            return "video rendered frame count did not advance " +
                "($previousRenderedFrames -> $renderedFrames) while audio position moved " +
                "${previousPositionMs}->${positionMs}"
        }
        if (positionMs <= previousPositionMs && !positionAdvanced) {
            return "playback position stalled at $positionMs"
        }
        return null
    }
}

private object ShieldOptIn {
    private val args get() = InstrumentationRegistry.getArguments()

    fun enabled(): Boolean =
        args.getString("shieldStability")?.equals("true", ignoreCase = true) == true

    fun zaps(): Int =
        args.getString("shieldStabilityZaps")?.toIntOrNull()?.takeIf { it > 0 } ?: 1000

    fun continuousHours(): Double =
        args.getString("shieldStabilityHours")?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 3.0

    fun checkIntervalSeconds(): Long =
        args.getString("shieldStabilityCheckSeconds")?.toLongOrNull()?.takeIf { it > 0L } ?: 60L
}
