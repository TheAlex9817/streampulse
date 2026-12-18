package com.iptvplayer.core.player.timeshift

import android.content.Context
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.AppSettings
import com.iptvplayer.core.data.prefs.TimeshiftStorage
import com.iptvplayer.core.player.IptvPlayer
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Instant replay is planned against the local timeshift window only: the
 * position it starts from must be a real rewind of the picture, and a second
 * that the ring no longer keeps is refused instead of clamped into a lie.
 *
 * Everything here is in the main player's own window coordinates. The ring's
 * cumulative published edge is deliberately not part of the mapping: after a
 * re-prepare on a retained ring the window origin moves, and a cumulative
 * number would report the whole retained head as "behind live".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InstantReplayTest {

    private val loopback = "http://127.0.0.1:43210/index.m3u8"

    /** A local window of [windowMs], with the player reporting [durationMs] for it. */
    private fun window(windowMs: Long, durationMs: Long = windowMs) =
        InstantReplay.Window(playlistUrl = loopback, windowMs = windowMs, durationMs = durationMs)

    @Test
    fun `no local window means no replay`() {
        val plan = InstantReplay.plan(null, positionMs = 10_000, seconds = 15)
        assertEquals(InstantReplay.Plan.Unavailable(InstantReplay.Reason.NoLocalBuffer), plan)
        assertFalse(InstantReplay.canReplay(null, 10_000, 15))
    }

    @Test
    fun `casting never replays even with a local window`() {
        val plan = InstantReplay.plan(
            window = window(60_000),
            positionMs = 60_000,
            seconds = 15,
            casting = true,
        )
        assertEquals(InstantReplay.Plan.Unavailable(InstantReplay.Reason.Casting), plan)
    }

    @Test
    fun `the replay starts its length before the picture and ends where it is`() {
        // 60 s kept, the picture at the newest second: the replay is the last 15 s.
        val plan = InstantReplay.plan(window(60_000), positionMs = 60_000, seconds = 15)
        assertEquals(InstantReplay.Plan.Play(loopback, startMs = 45_000, endMs = 60_000), plan)
    }

    @Test
    fun `a re-anchored window is mapped by its own duration, not the published edge`() {
        // The ring had already published 600 s when the player re-prepared on it.
        // currentPosition restarts in the new window, so at 60_000 near the edge
        // the replay is the last 15 s of that window - not a 540 s rewind that
        // would land before the retained ring and be refused.
        val reAnchored = window(windowMs = 60_000, durationMs = 60_000)
        val plan = InstantReplay.plan(reAnchored, positionMs = 60_000, seconds = 15)
        assertEquals(InstantReplay.Plan.Play(loopback, startMs = 45_000, endMs = 60_000), plan)

        // The same formula on a long un-evicted window: no cumulative drift either.
        val rolling = window(windowMs = 600_000, durationMs = 600_000)
        assertEquals(
            InstantReplay.Plan.Play(loopback, startMs = 585_000, endMs = 600_000),
            InstantReplay.plan(rolling, positionMs = 600_000, seconds = 15),
        )
    }

    @Test
    fun `the rewind follows a delayed viewer from its own position`() {
        // The viewer paused 30 s behind the edge: the replay starts 15 s before
        // the picture, at 15 s in the window, not at the live edge.
        val plan = InstantReplay.plan(window(60_000), positionMs = 30_000, seconds = 15)
        assertEquals(InstantReplay.Plan.Play(loopback, startMs = 15_000, endMs = 30_000), plan)
    }

    @Test
    fun `a changed window before opening plans in the new coordinates`() {
        val before = window(windowMs = 60_000, durationMs = 60_000)
        val after = window(windowMs = 40_000, durationMs = 40_000)
        assertEquals(
            InstantReplay.Plan.Play(loopback, startMs = 45_000, endMs = 60_000),
            InstantReplay.plan(before, positionMs = 60_000, seconds = 15),
        )
        // Re-planned against the shrunken window right before opening: the same
        // picture second maps 20 s later, and the replay still fits.
        assertEquals(
            InstantReplay.Plan.Play(loopback, startMs = 25_000, endMs = 40_000),
            InstantReplay.plan(after, positionMs = 40_000, seconds = 15),
        )
    }

    @Test
    fun `the thirty second replay reaches further back than the fifteen`() {
        val short = InstantReplay.plan(window(60_000), 60_000, 15) as InstantReplay.Plan.Play
        val long = InstantReplay.plan(window(60_000), 60_000, 30) as InstantReplay.Plan.Play
        assertEquals(30_000L, long.startMs)
        assertEquals(short.startMs - 15_000L, long.startMs)
    }

    @Test
    fun `a second already evicted from the ring is refused`() {
        // 20 s kept but the picture is already 15 s behind the edge: only 5 s of
        // the requested 15 s before it are still in the ring.
        val plan = InstantReplay.plan(window(20_000), positionMs = 5_000, seconds = 15)
        assertEquals(InstantReplay.Plan.Unavailable(InstantReplay.Reason.InsufficientBuffer), plan)
    }

    @Test
    fun `a picture older than the whole retained ring is refused`() {
        // The viewer is so far behind that the ring has evicted past the picture:
        // the whole window is ahead of it.
        val plan = InstantReplay.plan(window(60_000), positionMs = 0, seconds = 15)
        assertEquals(InstantReplay.Plan.Unavailable(InstantReplay.Reason.InsufficientBuffer), plan)
    }

    @Test
    fun `a window of exactly the replay plus one segment still plays`() {
        // The start keeps one segment of lead over the eviction boundary.
        val exact = InstantReplay.plan(window(17_000), 17_000, seconds = 15)
        assertTrue(exact is InstantReplay.Plan.Play)
        assertEquals(2_000L, (exact as InstantReplay.Plan.Play).startMs)

        val tooShort = InstantReplay.plan(window(16_999), 16_999, seconds = 15)
        assertEquals(
            InstantReplay.Plan.Unavailable(InstantReplay.Reason.InsufficientBuffer),
            tooShort,
        )
    }

    @Test
    fun `a player without a window duration yet is not replayed`() {
        // The ring has data but the player has not opened its live window.
        val plan = InstantReplay.plan(window(60_000, durationMs = 0), positionMs = 0, seconds = 15)
        assertEquals(InstantReplay.Plan.Unavailable(InstantReplay.Reason.NotStarted), plan)
    }

    @Test
    fun `a position outside the reported window is refused instead of guessed`() {
        // An ad or a stale position: the second cannot be mapped into the window.
        assertEquals(
            InstantReplay.Plan.Unavailable(InstantReplay.Reason.UnknownPosition),
            InstantReplay.plan(window(60_000), positionMs = 61_000, seconds = 15),
        )
        assertEquals(
            InstantReplay.Plan.Unavailable(InstantReplay.Reason.UnknownPosition),
            InstantReplay.plan(window(60_000), positionMs = -1, seconds = 15),
        )
    }

    @Test
    fun `the replay window closes when it catches the picture`() {
        val tracker = InstantReplayTracker(startMs = 10_000, seconds = 15, now = { 0L })
        assertTrue(tracker.update(positionMs = 24_999))
        assertFalse(tracker.update(positionMs = 25_000))
        assertEquals(25_000L, tracker.endMs)
        assertFalse("a closed replay never reopens", tracker.update(positionMs = 20_000))
        assertFalse(tracker.failed)
    }

    @Test
    fun `the natural end is an end, not a failure`() {
        // The secondary player reached the end of the retained window: that is
        // the replay finishing, and it must not raise the failure notice.
        val tracker = InstantReplayTracker(startMs = 10_000, seconds = 15, now = { 0L })
        assertFalse(tracker.update(positionMs = 12_000, ended = true))
        assertFalse(tracker.failed)
        assertTrue(tracker.isOver)
    }

    @Test
    fun `a real failure is marked as one`() {
        val tracker = InstantReplayTracker(startMs = 10_000, seconds = 15, now = { 0L })
        assertFalse(tracker.update(positionMs = 12_000, failed = true))
        assertTrue(tracker.failed)
    }

    @Test
    fun `a stuck replay closes at its deadline`() {
        var clock = 1_000L
        val tracker = InstantReplayTracker(startMs = 10_000, seconds = 15, now = { clock })
        assertTrue(tracker.update(positionMs = 10_000))
        clock += 15_000 + InstantReplayTracker.GRACE_MS - 1
        assertTrue(tracker.update(positionMs = 10_000))
        clock += 1
        assertFalse("the second decoder must not outlive its grace", tracker.update(positionMs = 10_000))
    }

    @Test
    fun `a player without a local timeshift has nothing to replay`() {
        val context: Context = RuntimeEnvironment.getApplication()
        val player = IptvPlayer(
            context,
            OkHttpClient(),
            "ua",
            AppSettings(timeshiftEnabled = false),
            enableCast = false,
        )
        try {
            assertNull("direct live has no local window", player.replayWindow())
        } finally {
            player.release()
        }
    }

    @Test
    fun `a live channel exposes its loopback ring as the replay window`() {
        val frames = (0..10).map { step ->
            TsFixture.Frame(pts = step * 180_000L, keyframe = true)
        }
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(Buffer().write(TsFixture.stream(frames))))
        server.start()
        val context: Context = RuntimeEnvironment.getApplication()
        val player = IptvPlayer(
            context,
            OkHttpClient(),
            "ua",
            AppSettings(
                timeshiftEnabled = true,
                timeshiftStorage = TimeshiftStorage.Ram,
                timeshiftMb = 16,
            ),
            enableCast = false,
        )
        try {
            player.play(server.url("/live.ts").toString(), StreamKind.LIVE)
            val window = awaitWindow(player) { it.windowMs >= 17_000 }
            assertNotNull("a playing channel must offer its local window: ${diagnose(player)}", window)
            window!!
            assertTrue(
                "the replay reads this device, got ${window.playlistUrl}",
                window.playlistUrl.startsWith("http://127.0.0.1:"),
            )
            assertTrue("the window must report a duration", window.durationMs > 0)

            // The picture at the player's own edge: 15 s back is still in the ring.
            val plan = InstantReplay.plan(window, positionMs = window.durationMs, seconds = 15)
            assertTrue("a 15 s replay must fit a ${window.windowMs} ms window, got $plan", plan is InstantReplay.Plan.Play)
            val play = plan as InstantReplay.Plan.Play
            assertEquals(window.playlistUrl, play.playlistUrl)
            assertTrue("the replay must rewind before the picture", play.startMs < window.durationMs)
        } finally {
            player.release()
            server.shutdown()
        }
    }

    @Test
    fun `a retried player on the retained ring still plans in window coordinates`() {
        val frames = (0..10).map { step ->
            TsFixture.Frame(pts = step * 180_000L, keyframe = true)
        }
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(Buffer().write(TsFixture.stream(frames))))
        server.start()
        val context: Context = RuntimeEnvironment.getApplication()
        val player = IptvPlayer(
            context,
            OkHttpClient(),
            "ua",
            AppSettings(
                timeshiftEnabled = true,
                timeshiftStorage = TimeshiftStorage.Ram,
                timeshiftMb = 16,
            ),
            enableCast = false,
        )
        try {
            player.play(server.url("/live.ts").toString(), StreamKind.LIVE)
            val before = awaitWindow(player) { it.windowMs >= 17_000 }
            assertNotNull(before)

            // A retry re-prepares the player on the same ring: the window origin
            // moves but the ring does not, so the mapping must not drift by it.
            player.retry()
            val after = awaitWindow(player) { it.durationMs > 0 }
            assertNotNull("the retained ring must stay replayable after a retry", after)
            after!!
            val plan = InstantReplay.plan(after, positionMs = after.durationMs, seconds = 15)
            assertTrue("re-anchor left $plan on a ${after.windowMs} ms ring", plan is InstantReplay.Plan.Play)
            assertEquals(
                (plan as InstantReplay.Plan.Play).endMs,
                after.durationMs,
            )
        } finally {
            player.release()
            server.shutdown()
        }
    }

    @Test
    fun `a squeezed ring refuses a replay longer than what it retains`() {
        val frames = (0..10).map { step ->
            TsFixture.Frame(pts = step * 180_000L, keyframe = true)
        }
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(Buffer().write(TsFixture.stream(frames))))
        server.start()
        val context: Context = RuntimeEnvironment.getApplication()
        val player = IptvPlayer(
            context,
            OkHttpClient(),
            "ua",
            // A zero budget keeps only the two segments the ring never drops.
            AppSettings(
                timeshiftEnabled = true,
                timeshiftStorage = TimeshiftStorage.Ram,
                timeshiftMb = 0,
            ),
            enableCast = false,
        )
        try {
            player.play(server.url("/live.ts").toString(), StreamKind.LIVE)
            val window = awaitWindow(player) { it.windowMs > 0 }
            assertNotNull(window)
            window!!
            assertTrue("the budget must squeeze the ring, got ${window.windowMs}", window.windowMs < 15_000)
            val plan = InstantReplay.plan(window, positionMs = window.durationMs, seconds = 15)
            assertEquals(InstantReplay.Plan.Unavailable(InstantReplay.Reason.InsufficientBuffer), plan)
        } finally {
            player.release()
            server.shutdown()
        }
    }

    private fun diagnose(player: IptvPlayer): String {
        val active = player.activePlayer
        val timeline = active.currentTimeline
        val window = androidx.media3.common.Timeline.Window()
        if (!timeline.isEmpty) timeline.getWindow(active.currentMediaItemIndex, window)
        return "uri=${active.currentMediaItem?.localConfiguration?.uri} " +
            "seekable=${active.isCurrentMediaItemSeekable} live=${active.isCurrentMediaItemLive} " +
            "position=${active.currentPosition} duration=${active.duration} " +
            "timelineEmpty=${timeline.isEmpty} windowDuration=${window.durationMs}"
    }

    private fun awaitWindow(
        player: IptvPlayer,
        timeoutMs: Long = 10_000,
        condition: (InstantReplay.Window) -> Boolean,
    ): InstantReplay.Window? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            // ExoPlayer applies its timeline updates on the main thread; the
            // Robolectric looper is paused unless the test drains it.
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val window = player.replayWindow()
            if (window != null && condition(window)) return window
            Thread.sleep(25)
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        return player.replayWindow()?.takeIf(condition)
    }
}
