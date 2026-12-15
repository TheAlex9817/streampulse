package com.iptvplayer.core.bench

import java.util.Locale
import kotlin.math.sqrt

/**
 * Shared measuring stick for the benchmark harness.
 *
 * Every case warms the JIT first, then runs the same block [runs] times and
 * reports the median plus the variance of the samples (and its square root,
 * the standard deviation, in the same unit as the median). Inputs stay fixed
 * and the sink keeps results alive so the compiler cannot discard the work.
 *
 * Run with: `./gradlew :core:testDebugUnitTest --tests '*Benchmarks*' -i`
 */
internal object Bench {

    const val RUNS = 5
    const val WARMUP = 2

    private var sink: Any? = null

    fun measure(
        name: String,
        runs: Int = RUNS,
        warmup: Int = WARMUP,
        prepare: () -> Unit = {},
        block: () -> Any?,
    ) {
        repeat(warmup) {
            prepare()
            sink = block()
        }
        val millis = (1..runs).map {
            prepare()
            val start = System.nanoTime()
            sink = block()
            (System.nanoTime() - start) / 1_000_000.0
        }.sorted()
        val median = millis[millis.size / 2]
        val mean = millis.average()
        val variance = millis.sumOf { (it - mean) * (it - mean) } / millis.size
        val sd = sqrt(variance)
        println(
            String.format(
                Locale.ROOT,
                "BENCH %-38s median=%8.2f ms  mean=%8.2f  var=%10.2f ms^2  sd=%7.2f  min=%8.2f  max=%8.2f  runs=%d warmup=%d",
                name, median, mean, variance, sd, millis.first(), millis.last(), runs, warmup,
            ),
        )
    }
}
