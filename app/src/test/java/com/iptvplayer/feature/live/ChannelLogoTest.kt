package com.iptvplayer.feature.live

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import com.iptvplayer.core.data.logo.PublicLogoIndex
import com.iptvplayer.core.ui.theme.IptvTheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A/B characterisation of the fallback lookup in [ChannelLogo].
 *
 * The composable under test is the production [rememberFallbackLogoUrl]; only
 * its caller is a test harness that records the returned URL. The real
 * [PublicLogoIndex] is loaded from the shipped asset and every fallback lookup
 * goes through a counter that wraps the real `resolve`, so no image is ever
 * requested and no test-only copy of the decision exists.
 *
 * The mixed workload replays a navigation through healthy, missing and
 * provider-failed logos; the all-fallback workload is the positive control
 * that proves the counter sees every lookup. Two warmups plus five samples of
 * each workload give the medians and sample variances.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChannelLogoTest {

    @get:Rule
    val compose = createComposeRule()

    private class CallCounter {
        var calls = 0
        var nanos = 0L

        fun resolve(name: String?): String? {
            calls++
            val start = System.nanoTime()
            val url = PublicLogoIndex.resolve(name)
            nanos += System.nanoTime() - start
            return url
        }

        fun reset() {
            calls = 0
            nanos = 0L
        }
    }

    private data class Row(
        val id: String,
        val name: String,
        val url: String?,
        val failProvider: Boolean = false,
    )

    private data class Frame(val rows: List<Row>)

    private data class Run(val calls: Int, val nanos: Long)

    private val counter = CallCounter()
    private val fallbacks = mutableMapOf<String, String?>()
    private val providerFailed = mutableStateMapOf<String, Boolean>()
    private var runId by mutableStateOf(0)
    private var rows by mutableStateOf<List<Row>>(emptyList())

    @Before
    fun loadIndex() {
        PublicLogoIndex.ensureLoaded(RuntimeEnvironment.getApplication())
    }

    private fun content(resolvePublic: (String?) -> String? = counter::resolve) {
        compose.setContent {
            IptvTheme {
                key(runId) {
                    Column {
                        rows.forEach { row ->
                            key(row.id) {
                                fallbacks[row.id] = rememberFallbackLogoUrl(
                                    providerUrl = row.url,
                                    providerFailed = providerFailed[row.id] == true,
                                    name = row.name,
                                    resolvePublic = resolvePublic,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /** Replays [frames] as a fresh composition and returns the lookups it made. */
    private fun drive(frames: List<Frame>): Run {
        counter.reset()
        rows = emptyList()
        providerFailed.clear()
        fallbacks.clear()
        runId++
        compose.waitForIdle()
        for (frame in frames) {
            fallbacks.clear()
            rows = frame.rows
            compose.waitForIdle()
            for (row in frame.rows.filter { it.failProvider }) {
                providerFailed[row.id] = true
                compose.waitForIdle()
            }
        }
        return Run(counter.calls, counter.nanos)
    }

    private fun mixedFrames(count: Int): List<Frame> = (0 until count).map { frame ->
        Frame(
            (0 until ROWS_PER_FRAME).map { i ->
                val n = frame * ROWS_PER_FRAME + i
                val name = NAMES[n % NAMES.size]
                when (n % 5) {
                    0, 1, 2 -> Row("m$n", name, "https://logos.example/healthy/$n.png")
                    3 -> Row("m$n", name, null)
                    else -> Row(
                        "m$n",
                        name,
                        "https://logos.example/failed/$n.png",
                        failProvider = true,
                    )
                }
            },
        )
    }

    private fun allFallbackFrames(count: Int): List<Frame> = (0 until count).map { frame ->
        Frame(
            (0 until ROWS_PER_FRAME).map { i ->
                val n = frame * ROWS_PER_FRAME + i
                Row("f$n", NAMES[n % NAMES.size], null)
            },
        )
    }

    /** Rows whose provider logo is missing or fails, so the index is consulted. */
    private fun fallbackRows(frames: List<Frame>): Int = frames.sumOf { frame ->
        frame.rows.count { row -> row.url.isNullOrBlank() || row.failProvider }
    }

    private fun totalRows(frames: List<Frame>): Int = frames.sumOf { it.rows.size }

    private fun report(label: String, runs: List<Run>, lazyExpected: Int, eagerExpected: Int) {
        val nanos = runs.map { it.nanos }
        val sorted = nanos.sorted()
        val mean = nanos.average()
        val variance = nanos.sumOf { (it - mean) * (it - mean) } / (nanos.size - 1)
        fun num(value: Double) = String.format(Locale.ROOT, "%.0f", value)
        println(
            "LOGO092_BENCH workload=$label warmups=$WARMUPS samples=${runs.size} " +
                "calls=${runs.map { it.calls }} expectedLazy=$lazyExpected expectedEager=$eagerExpected " +
                "fallbackNanos=$nanos " +
                "medianNanos=${sorted[sorted.size / 2]} meanNanos=${num(mean)} " +
                "varianceNanos2=${num(variance)} minNanos=${sorted.first()} maxNanos=${sorted.last()}",
        )
    }

    @Test
    fun `public logo lookup only runs when the provider logo cannot be shown`() {
        // Real asset, real index: without this the whole comparison is meaningless.
        assertNotNull(
            "the shipped public logo asset did not load",
            PublicLogoIndex.resolve(CONTROL_NAME),
        )

        val mixed = mixedFrames(FRAMES)
        val allFallback = allFallbackFrames(FRAMES)
        val mixedLazy = fallbackRows(mixed)
        val mixedEager = totalRows(mixed)
        val allRows = totalRows(allFallback)

        content()
        repeat(WARMUPS) {
            drive(mixed)
            drive(allFallback)
        }
        val mixedRuns = List(SAMPLES) { drive(mixed) }
        val controlRuns = List(SAMPLES) { drive(allFallback) }

        report("mixed", mixedRuns, mixedLazy, mixedEager)
        report("all-fallback", controlRuns, allRows, allRows)

        // Positive control: when no provider logo exists, every row must look
        // the fallback up. This passes on both variants and proves the counter.
        assertEquals(
            "positive control: every fallback row must consult the index",
            List(SAMPLES) { allRows },
            controlRuns.map { it.calls },
        )
        // The measured decision: a healthy provider logo must cost no lookup.
        assertEquals(
            "healthy provider logos must not consult the public index",
            List(SAMPLES) { mixedLazy },
            mixedRuns.map { it.calls },
        )
    }

    @Test
    fun `fallback lookup follows provider state and channel identity`() {
        val id = "t1"
        content()
        counter.reset()

        fun show(url: String?, name: String, failed: Boolean = false) {
            rows = listOf(Row(id, name, url))
            providerFailed[id] = failed
            compose.waitForIdle()
        }

        // Healthy provider logo: no lookup at all.
        show("https://logos.example/ok.png", CONTROL_NAME)
        assertEquals(0, counter.calls)
        assertNull(fallbacks[id])

        // Missing provider URL: one lookup.
        show(null, CONTROL_NAME)
        assertEquals(1, counter.calls)
        assertNotNull(fallbacks[id])

        // A provider failure for the same channel reuses the remembered lookup.
        show(null, CONTROL_NAME, failed = true)
        assertEquals(1, counter.calls)

        // A different channel resolves again.
        show(null, "DAZN LALIGA 2 HD")
        assertEquals(2, counter.calls)

        // Healthy again: the fallback leaves the composition.
        show("https://logos.example/ok.png", "DAZN LALIGA 2 HD")
        assertEquals(2, counter.calls)
        assertNull(fallbacks[id])

        // Back to a missing URL: the forgotten lookup runs again.
        show(null, "DAZN LALIGA 2 HD")
        assertEquals(3, counter.calls)

        // No public match: the caller gets null and draws the initials tile.
        show(null, "zzzz qqqq xxxx")
        assertEquals(4, counter.calls)
        assertNull(fallbacks[id])
    }

    @Test
    fun `identical failed provider and public URL falls back to initials`() {
        val same = "https://logos.example/same.png"
        val other = "https://logos.example/other.png"
        val requested = mutableListOf<String?>()
        content { name ->
            requested += name
            same
        }

        val id = "t2"
        rows = listOf(Row(id, CONTROL_NAME, same))
        providerFailed[id] = true
        compose.waitForIdle()

        // The index returns exactly the URL the provider already failed: the
        // helper must not hand it back for an endless retry.
        assertEquals(1, requested.size)
        assertNull(fallbacks[id])

        // Same channel, a different failed provider URL: the index URL is no
        // longer identical, so it is allowed again, still from the remembered
        // lookup.
        rows = listOf(Row(id, CONTROL_NAME, other))
        compose.waitForIdle()
        assertEquals(1, requested.size)
        assertEquals(same, fallbacks[id])
    }

    private companion object {
        const val CONTROL_NAME = "|ES| M+ LALIGA TV FHD (HEVC)"
        const val ROWS_PER_FRAME = 24
        const val FRAMES = 6
        const val WARMUPS = 2
        const val SAMPLES = 5
        val NAMES = listOf(
            "|ES| M+ LALIGA TV FHD (HEVC)",
            "DAZN LALIGA 2 HD",
            "Canal Andalucía",
            "URUGUAY HD | VTV",
            "TIGO SPORTS | BOLIVIA",
            "CINE HD | SHOWTIME",
            "La 1",
            "Antena 3",
            "Movistar Plus+",
            "ESPN 2",
            "Fox Sports",
            "TNT Sports",
            "Discovery Channel",
            "National Geographic",
            "Canal 24 Horas",
        )
    }
}
