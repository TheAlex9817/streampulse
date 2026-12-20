package com.iptvplayer.feature.guide

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.iptvplayer.core.ui.components.MonoLabel
import com.iptvplayer.core.ui.theme.IptvTheme
import kotlin.math.sqrt
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A/B probe and safety proofs for the measure cache inside [pinToViewport], on
 * the isolated copy only.
 *
 * [Variant.LAYOUT_PIN] is the previous implementation (re-measure on every
 * layout pass); [Variant.CACHED_PIN] is the production one. The grid is a
 * faithful miniature of [GuideGrid]'s row structure: one shared [ScrollState],
 * 30-minute slots, 100 scroll steps of 8 px, two warmup passes and five sample
 * passes per variant, alternated so text measurement caches are warm for both.
 *
 * Timings are evidence, not a build gate. The deterministic assertions are: the
 * cache never changes a pixel, it cuts the content measures far below one per
 * cell, and the content-change cases below always re-measure.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1080dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GuideCellMeasureProbeTest {

    @get:Rule
    val compose = createComposeRule()

    private enum class Variant { LAYOUT_PIN, CACHED_PIN }

    private class StepStats {
        var layoutCalls = 0
        var layoutNanos = 0L
        var drawNanos = 0L

        fun reset() {
            layoutCalls = 0
            layoutNanos = 0L
            drawNanos = 0L
        }
    }

    private data class StepSample(
        val frameNanos: Long,
        val layoutCalls: Int,
        val layoutNanos: Long,
        val drawNanos: Long,
    )

    private class VariantSummary(
        val variant: Variant,
        val frameMedianMs: Double,
        val frameVarianceMs2: Double,
        val layoutMedianMs: Double,
        val layoutCallsMedian: Double,
        val layoutCallsMean: Double,
    )

    // --- A/B measurement ----------------------------------------------------

    @Test
    fun `measure cache keeps pixels identical and cuts layout calls`() {
        val scroll = ScrollState(0)
        val stats = StepStats()
        var variant by mutableStateOf(Variant.LAYOUT_PIN)

        compose.setContent {
            IptvTheme {
                ProbeGrid(scroll = scroll, stats = stats, variant = variant)
            }
        }
        compose.waitForIdle()
        println("GUIDE_CELL_PROBE maxValue=${scroll.maxValue} viewport=${scroll.viewportSize}")

        repeat(WARMUPS) {
            Variant.entries.forEach { candidate ->
                switchTo(candidate) { variant = it }
                runPass(scroll, stats, record = false)
            }
        }

        val samples = Variant.entries.associateWith { mutableListOf<List<StepSample>>() }
        repeat(SAMPLES) {
            Variant.entries.forEach { candidate ->
                switchTo(candidate) { variant = it }
                samples.getValue(candidate) += runPass(scroll, stats, record = true)
            }
        }

        val summaries = Variant.entries.map { candidate -> summarize(candidate, samples.getValue(candidate)) }
        summaries.forEach(::report)

        val layout = summaries.first { it.variant == Variant.LAYOUT_PIN }
        val cached = summaries.first { it.variant == Variant.CACHED_PIN }
        val deltaMs = layout.frameMedianMs - cached.frameMedianMs
        val noiseMs = maxOf(sqrt(layout.frameVarianceMs2), sqrt(cached.frameVarianceMs2))
        // Wall-clock frame time is reported, never asserted: a loaded CI runner
        // can inflate the variance and flake the gate, while the two deterministic
        // properties below (measures per step and pixel identity) already prove
        // the cache. The numbers stay in the log for the human decision.
        println(
            "GUIDE_CELL_PROBE compare metricOnly=true deltaMs=%.4f noiseMs=%.4f fasterBeyondVariance=%s"
                .format(deltaMs, noiseMs, deltaMs > FASTER_FACTOR * noiseMs),
        )

        // Hard, deterministic checks: the uncached pin re-measures every cell on
        // every step, the cached one only the cells whose constraints changed.
        assertTrue(
            "uncached pin re-measures every cell, calls=${layout.layoutCallsMean}",
            layout.layoutCallsMean >= ROWS * SLOTS.toDouble(),
        )
        assertTrue(
            "cached pin must re-measure far fewer cells, calls=${cached.layoutCallsMean}",
            cached.layoutCallsMean < ROWS * SLOTS / 12.0,
        )
        println(
            "GUIDE_CELL_PROBE layout metricOnly=true uncachedMs=%.4f cachedMs=%.4f"
                .format(layout.layoutMedianMs, cached.layoutMedianMs),
        )

        // Pinning, now line and traversal order still match.
        val positions = listOf(0, 300, 400)
        val lefts = mutableMapOf<Variant, Map<Int, List<Int>>>()
        val nowLefts = mutableMapOf<Variant, List<Int>>()
        val order = mutableMapOf<Variant, List<Int>>()
        Variant.entries.forEach { candidate ->
            switchTo(candidate) { variant = it }
            lefts[candidate] = positions.associateWith { position ->
                settleScroll(scroll, position)
                listOf(0, 1, 2, 3).map { cell ->
                    compose.onNodeWithText(title(0, cell), useUnmergedTree = true)
                        .fetchSemanticsNode().boundsInRoot.left.toInt()
                }
            }
            nowLefts[candidate] = positions.map { position ->
                settleScroll(scroll, position)
                compose.onNodeWithTag(NOW_LINE, useUnmergedTree = true)
                    .fetchSemanticsNode().boundsInRoot.left.toInt()
            }
            settleScroll(scroll, 400)
            order[candidate] = compose.onAllNodes(hasClickAction(), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .map { it.boundsInRoot.left.toInt() }
        }
        assertEquals("pinning left edges must match", lefts[Variant.LAYOUT_PIN], lefts[Variant.CACHED_PIN])
        assertEquals("now line must match", nowLefts[Variant.LAYOUT_PIN], nowLefts[Variant.CACHED_PIN])
        assertEquals("traversal order must match", order[Variant.LAYOUT_PIN], order[Variant.CACHED_PIN])

        // Pixel identity: the whole acceptance.
        positions.forEach { position ->
            switchTo(Variant.LAYOUT_PIN) { variant = it }
            settleScroll(scroll, position)
            val a = pixels()
            switchTo(Variant.CACHED_PIN) { variant = it }
            settleScroll(scroll, position)
            val b = pixels()
            val diff = diff(a, b)
            println("GUIDE_CELL_PROBE screenshot positionPx=$position ${diff.summary}")
            assertEquals("screenshot at $position must be identical ($diff)", 0, diff.count)
        }
    }

    // --- safety proofs ------------------------------------------------------

    @Test
    fun `a title accepted while scrolled updates immediately`() {
        var longTitle by mutableStateOf(false)
        val scroll = ScrollState(0)
        val stats = StepStats()
        compose.setContent {
            IptvTheme {
                ProbeGrid(
                    scroll = scroll,
                    stats = stats,
                    variant = Variant.CACHED_PIN,
                    rows = SMALL_ROWS,
                    slots = SMALL_SLOTS,
                    titleFor = { row, slot ->
                        when {
                            row != 0 || slot != 2 -> title(row, slot)
                            longTitle -> longTitle(0, 2)
                            else -> SHORT_TITLE
                        }
                    },
                )
            }
        }
        compose.waitForIdle()
        val maxWidthPx = cellMaxWidthPx(scroll)
        settleScroll(scroll, 400)

        val shortBounds = titleBounds(SHORT_TITLE)
        longTitle = true
        compose.waitForIdle()
        val acceptedBounds = titleBounds(longTitle(0, 2))
        println("GUIDE_CELL_PROBE titleUpdate short=${shortBounds.width} long=${acceptedBounds.width} max=$maxWidthPx")

        assertTrue("the short title must not fill the block", shortBounds.width < maxWidthPx - 16)
        assertEquals(
            "the accepted title must be laid out at the pinned width",
            maxWidthPx - 16,
            acceptedBounds.width.toInt(),
        )
    }

    @Test
    fun `a cell entering or leaving the pinned region re-measures`() {
        val scroll = ScrollState(0)
        val stats = StepStats()
        compose.setContent {
            IptvTheme {
                ProbeGrid(
                    scroll = scroll,
                    stats = stats,
                    variant = Variant.CACHED_PIN,
                    rows = SMALL_ROWS,
                    slots = SMALL_SLOTS,
                    titleFor = { row, slot -> longTitle(row, slot) },
                )
            }
        }
        compose.waitForIdle()

        settleScroll(scroll, 380)
        val before = titleBounds(longTitle(0, 2)).width
        settleScroll(scroll, 388)
        val inside = titleBounds(longTitle(0, 2)).width
        settleScroll(scroll, 380)
        val back = titleBounds(longTitle(0, 2)).width
        println("GUIDE_CELL_PROBE pinRegion before=$before inside=$inside back=$back")

        assertEquals("entering the pinned region must shrink the box by the shift", (before - 4).toInt(), inside.toInt())
        assertEquals("leaving the pinned region must restore the box", before.toInt(), back.toInt())
    }

    @Test
    fun `a changed slot list or scale re-measures`() {
        var cellWidth by mutableStateOf(CELL_WIDTH)
        var slots by mutableStateOf(SMALL_SLOTS)
        val scroll = ScrollState(0)
        val stats = StepStats()
        compose.setContent {
            IptvTheme {
                ProbeGrid(
                    scroll = scroll,
                    stats = stats,
                    variant = Variant.CACHED_PIN,
                    rows = SMALL_ROWS,
                    slots = slots,
                    cellWidth = cellWidth,
                    titleFor = { row, slot -> longTitle(row, slot) },
                )
            }
        }
        compose.waitForIdle()
        settleScroll(scroll, 400)
        val before = titleBounds(longTitle(0, 3)).width
        val beforeCount = rowZeroCount()

        // Scale: the slot is wider, so the unpinned cell's box is wider.
        cellWidth = 120.dp
        compose.waitForIdle()
        settleScroll(scroll, 400)
        val scaled = titleBounds(longTitle(0, 3)).width

        // Slot list: fewer slots drop the trailing cells.
        slots = SMALL_SLOTS - 4
        compose.waitForIdle()
        val afterCount = rowZeroCount()
        println("GUIDE_CELL_PROBE slotList before=$before scaled=$scaled count=$beforeCount->$afterCount")

        assertTrue("a wider slot must re-measure the box, before=$before scaled=$scaled", scaled > before)
        assertEquals("a shorter slot list must drop its cells", SMALL_SLOTS - 4, afterCount)
        assertEquals("the row count before the change", SMALL_SLOTS, beforeCount)
    }

    @Test
    fun `density changes are not crossed`() {
        var density by mutableStateOf(2f)
        val scroll = ScrollState(0)
        val stats = StepStats()
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = density, fontScale = 1f)) {
                IptvTheme {
                    ProbeGrid(
                        scroll = scroll,
                        stats = stats,
                        variant = Variant.CACHED_PIN,
                        rows = SMALL_ROWS,
                        slots = SMALL_SLOTS,
                        titleFor = { row, slot -> longTitle(row, slot) },
                    )
                }
            }
        }
        compose.waitForIdle()
        val at2 = titleBounds(longTitle(0, 0)).width
        density = 1.5f
        compose.waitForIdle()
        val at15 = titleBounds(longTitle(0, 0)).width
        println("GUIDE_CELL_PROBE density at2=$at2 at15=$at15")

        assertEquals("the block must follow the density", (at2 * 1.5f / 2f).toInt(), at15.toInt())
    }

    // --- measurement helpers ------------------------------------------------

    private fun switchTo(candidate: Variant, setter: (Variant) -> Unit) {
        setter(candidate)
        compose.waitForIdle()
    }

    /**
     * One frame under the harness.
     *
     * The probe has no animation or delay, so no clock time can move content
     * between steps. A strictly frozen clock was tried: `advanceTimeByFrame`
     * plus a Robolectric looper idle never executed the view measure pass
     * (zero measure calls observed), so `waitForIdle` - the call that does run
     * layout in this harness - drives each step.
     */
    private fun driveFrame() {
        compose.waitForIdle()
    }

    private fun settleScroll(scroll: ScrollState, position: Int) {
        runBlocking { scroll.scrollTo(position) }
        driveFrame()
    }

    private fun runPass(scroll: ScrollState, stats: StepStats, record: Boolean): List<StepSample> {
        runBlocking { scroll.scrollTo(0) }
        driveFrame()
        val out = ArrayList<StepSample>(STEPS)
        for (step in 1..STEPS) {
            runBlocking { scroll.scrollTo(step * STEP_PX) }
            stats.reset()
            val start = System.nanoTime()
            driveFrame()
            val frame = System.nanoTime() - start
            if (record) out += StepSample(frame, stats.layoutCalls, stats.layoutNanos, stats.drawNanos)
        }
        return out
    }

    private fun summarize(candidate: Variant, passes: List<List<StepSample>>): VariantSummary {
        val frames = mutableListOf<Double>()
        val layouts = mutableListOf<Double>()
        val calls = mutableListOf<Double>()
        passes.first().indices.forEach { step ->
            frames += median(passes.map { it[step].frameNanos / 1_000_000.0 })
            layouts += median(passes.map { it[step].layoutNanos / 1_000_000.0 })
            calls += median(passes.map { it[step].layoutCalls.toDouble() })
        }
        return VariantSummary(
            variant = candidate,
            frameMedianMs = median(frames),
            frameVarianceMs2 = median(passes.first().indices.map { step ->
                variance(passes.map { it[step].frameNanos / 1_000_000.0 })
            }),
            layoutMedianMs = median(layouts),
            layoutCallsMedian = median(calls),
            layoutCallsMean = calls.average(),
        )
    }

    private fun report(summary: VariantSummary) {
        println(
            "GUIDE_CELL_PROBE variant=${summary.variant} frameMedianMs=%.4f frameVarianceMs2=%.4f layoutMedianMs=%.4f layoutCallsMedian=%.1f layoutCallsMean=%.1f"
                .format(
                    summary.frameMedianMs,
                    summary.frameVarianceMs2,
                    summary.layoutMedianMs,
                    summary.layoutCallsMedian,
                    summary.layoutCallsMean,
                ),
        )
    }

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2 else sorted[middle]
    }

    private fun variance(values: List<Double>): Double {
        val mean = values.average()
        return values.sumOf { (it - mean) * (it - mean) } / (values.size - 1)
    }

    // --- pixels -------------------------------------------------------------

    private class Shot(val width: Int, val pixels: IntArray)

    private class PixelDiff(val count: Int, val summary: String)

    private fun pixels(): Shot {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return Shot(bitmap.width, pixels)
    }

    private fun diff(a: Shot, b: Shot): PixelDiff {
        var count = 0
        var minX = Int.MAX_VALUE
        var maxX = -1
        var minY = Int.MAX_VALUE
        var maxY = -1
        for (i in a.pixels.indices) {
            if (a.pixels[i] != b.pixels[i]) {
                count++
                val x = i % a.width
                val y = i / a.width
                minX = minOf(minX, x)
                maxX = maxOf(maxX, x)
                minY = minOf(minY, y)
                maxY = maxOf(maxY, y)
            }
        }
        return PixelDiff(count, "differingPixels=$count bounds=[$minX,$minY..$maxX,$maxY] total=${a.pixels.size}")
    }

    // --- semantics ----------------------------------------------------------

    private fun titleBounds(text: String) =
        compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun rowZeroCount() =
        compose.onAllNodesWithText("R0C", substring = true, useUnmergedTree = true)
            .fetchSemanticsNodes().size

    /** The un-pinned content width of a cell, in px, derived from the layout. */
    private fun cellMaxWidthPx(scroll: ScrollState): Int {
        settleScroll(scroll, 0)
        val first = titleBounds(title(0, 0)).left
        val second = titleBounds(title(0, 1)).left
        val density = (second - first) / CELL_WIDTH.value
        return ((CELL_WIDTH - 4.dp).value * density).toInt()
    }

    private fun title(row: Int, cell: Int) = "R${row}C$cell Programa de la parrilla"

    private fun longTitle(row: Int, cell: Int) =
        "R${row}C$cell Un título de programa larguísimo que no cabe en el bloque"

    // --- the miniature grid -------------------------------------------------

    @Composable
    private fun ProbeGrid(
        scroll: ScrollState,
        stats: StepStats,
        variant: Variant,
        rows: Int = ROWS,
        slots: Int = SLOTS,
        cellWidth: Dp = CELL_WIDTH,
        titleFor: (Int, Int) -> String = { row, slot -> title(row, slot) },
    ) {
        Column(Modifier.fillMaxSize()) {
            repeat(rows) { row ->
                Row(Modifier.fillMaxWidth().height(ROW_HEIGHT)) {
                    Box(Modifier.width(CHANNEL_WIDTH).fillMaxHeight())
                    Row(Modifier.fillMaxHeight().horizontalScroll(scroll)) {
                        repeat(slots) { slot ->
                            ProbeCell(
                                title = titleFor(row, slot),
                                startOffset = cellWidth * slot.toFloat(),
                                cellWidth = cellWidth,
                                scroll = scroll,
                                stats = stats,
                                variant = variant,
                            )
                        }
                    }
                }
            }
            Box(
                Modifier
                    .testTag(NOW_LINE)
                    .offset { IntOffset(NOW_LINE_DP.toInt() - scroll.value, 0) }
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }

    @Composable
    private fun ProbeCell(
        title: String,
        startOffset: Dp,
        cellWidth: Dp,
        scroll: ScrollState,
        stats: StepStats,
        variant: Variant,
    ) {
        Column(
            Modifier
                .width(cellWidth)
                .fillMaxHeight()
                .padding(2.dp)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                .clickable(onClick = {}),
        ) {
            Box(Modifier.fillMaxSize().clipToBounds()) {
                Column(
                    Modifier
                        .then(
                            when (variant) {
                                Variant.LAYOUT_PIN -> Modifier.pinToViewportUncached(scroll, startOffset)
                                Variant.CACHED_PIN -> Modifier.pinToViewport(scroll, startOffset)
                            },
                        )
                        .then(Modifier.probe(stats))
                        .fillMaxHeight(),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    MonoLabel(text = "12:00 – 13:00")
                }
            }
        }
    }

    /** The previous pin, kept verbatim as the A side of the probe. */
    private fun Modifier.pinToViewportUncached(scroll: ScrollState, startOffset: Dp): Modifier =
        this.layout { measurable, constraints ->
            val shift = (scroll.value - startOffset.roundToPx()).coerceAtLeast(0)
            val cap = (constraints.maxWidth - TitleKeepVisible.roundToPx()).coerceAtLeast(0)
            val pinned = shift.coerceAtMost(cap)
            val placeable = measurable.measure(
                constraints.copy(maxWidth = (constraints.maxWidth - pinned).coerceAtLeast(0)),
            )
            layout(constraints.maxWidth, placeable.height) { placeable.place(pinned, 0) }
        }

    /** Times the measure and draw of the content under the pin. */
    private fun Modifier.probe(stats: StepStats): Modifier =
        this.drawWithContent {
            val start = System.nanoTime()
            drawContent()
            stats.drawNanos += System.nanoTime() - start
        }.layout { measurable, constraints ->
            stats.layoutCalls++
            val start = System.nanoTime()
            val placeable = measurable.measure(constraints)
            stats.layoutNanos += System.nanoTime() - start
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }

    private companion object {
        const val ROWS = 16
        const val SLOTS = 48
        const val SMALL_ROWS = 2
        const val SMALL_SLOTS = 12
        const val STEPS = 100
        const val STEP_PX = 8
        const val WARMUPS = 2
        const val SAMPLES = 5
        const val FASTER_FACTOR = 3.0
        const val NOW_LINE = "now-line"
        const val NOW_LINE_DP = 200f
        const val SHORT_TITLE = "Corto"
        val ROW_HEIGHT = 64.dp
        val CELL_WIDTH = 96.dp
        val CHANNEL_WIDTH = 168.dp
    }
}
