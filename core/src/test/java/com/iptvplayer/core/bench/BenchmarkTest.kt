package com.iptvplayer.core.bench

import com.iptvplayer.core.data.parser.M3uEntry
import com.iptvplayer.core.data.parser.M3uParser
import com.iptvplayer.core.data.parser.XmltvParser
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPOutputStream

/**
 * Lightweight micro-benchmark for the hot parsing paths.
 *
 * Run with: ./gradlew test --tests "com.iptvplayer.core.bench.BenchmarkTest" -Dorg.gradle...
 * Numbers are printed to stdout (see "BENCH" lines). Not an assertion: it exists to
 * produce before/after measurements when optimizing.
 */
class BenchmarkTest {

    private fun time(label: String, block: () -> Unit) {
        // Warm up enough for the JIT: with two warmups the same code measured
        // 3-5x apart between runs.
        repeat(WARMUP) { block() }
        val start = System.nanoTime()
        repeat(ITERATIONS) { block() }
        val ms = (System.nanoTime() - start) / 1_000_000.0 / ITERATIONS
        println("BENCH $label: ${"%.2f".format(ms)} ms/op (avg over $ITERATIONS)")
    }

    @Test
    fun benchM3uParse() {
        val input = buildM3u(CHANNELS)
        val bytes = input.toByteArray(StandardCharsets.UTF_8)
        time("M3uParser.readAll($CHANNELS ch)") {
            parseAll(bytes)
        }
    }

    @Test
    fun benchM3uParseAttributes() {
        val sample = "#EXTINF:-1 tvg-id=\"x\" tvg-name=\"y\" group-title=\"g\" tvg-logo=\"http://l.png\" tvg-chno=\"42\",Name"
        time("M3uParser.parseAttributes") {
            repeat(10_000) { M3uParser.parseAttributes(sample) }
        }
    }

    @Test
    fun benchXmltvParse() {
        val xml = buildXmltv(PROGRAMMES)
        val bytes = xml.toByteArray(StandardCharsets.UTF_8)
        time("XmltvParser.parse($PROGRAMMES prog)") {
            XmltvParser().parse(ByteArrayInputStream(bytes), 0L, Long.MAX_VALUE) { }
        }
    }

    @Test
    fun benchXmltvParseGzip() {
        val xml = buildXmltv(PROGRAMMES)
        val gz = ByteArrayOutputStream()
        GZIPOutputStream(gz).use { it.write(xml.toByteArray(StandardCharsets.UTF_8)) }
        val bytes = gz.toByteArray()
        time("XmltvParser.parse gzip($PROGRAMMES prog)") {
            XmltvParser().parse(ByteArrayInputStream(bytes), 0L, Long.MAX_VALUE) { }
        }
    }

    @Test
    fun benchXmltvTime() {
        time("XmltvParser.parseXmltvTime x100k") {
            repeat(100_000) { XmltvParser.parseXmltvTime("20261017183000 +0200") }
        }
    }

    @Test
    fun benchImageUrlSanitize() {
        val url = "https://image.example.com/a.png tvg-country=ES\tfoo"
        time("sanitizeImageUrl x100k") {
            repeat(100_000) { com.iptvplayer.core.common.sanitizeImageUrl(url) }
        }
    }

    private fun buildM3u(n: Int): String = buildString {
        append("#EXTM3U url-tvg=\"http://epg\"\n")
        for (i in 0 until n) {
            append("#EXTINF:-1 tvg-id=\"ch$i\" tvg-name=\"Channel $i\" group-title=\"G\" tvg-logo=\"http://logo/$i.png\",Channel $i\n")
            append("http://stream/$i.m3u8\n")
        }
    }

    private fun buildXmltv(n: Int): String = buildString {
        append("<?xml version=\"1.0\"?><tv>\n")
        append("<channel id=\"c\"><display-name>C</display-name></channel>\n")
        for (i in 0 until n) {
            append("<programme channel=\"c\" start=\"20261017${String.format("%02d", i % 24)}0000 +0000\" stop=\"20261017${String.format("%02d", (i + 1) % 24)}0000 +0000\"><title>P$i</title><desc>d</desc></programme>\n")
        }
        append("</tv>")
    }

    companion object {
        private const val CHANNELS = 50_000
        private const val PROGRAMMES = 50_000
        private const val WARMUP = 3
        private const val ITERATIONS = 5
    }
}

/** The parser streams by design; this collects the entries for the measurement. */
private fun parseAll(bytes: ByteArray): List<M3uEntry> {
    val entries = ArrayList<M3uEntry>()
    M3uParser().parse(ByteArrayInputStream(bytes)) { entries += it }
    return entries
}
