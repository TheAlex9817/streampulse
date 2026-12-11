package com.iptvplayer.core.bench

import com.iptvplayer.core.data.parser.M3uParser
import com.iptvplayer.core.data.parser.XmltvParser
import com.iptvplayer.core.player.timeshift.MemorySegmentStore
import com.iptvplayer.core.player.timeshift.SegmentCutter
import com.iptvplayer.core.player.timeshift.TimeshiftRing
import com.iptvplayer.core.player.timeshift.TimeshiftSegment
import java.io.ByteArrayInputStream
import org.junit.Test

/**
 * The project's measuring stick.
 *
 * There was no benchmark harness, so "faster" had no meaning. These are not
 * assertions: each case prints its median over several runs, and the numbers
 * are compared between commits by hand. They run as ordinary unit tests so the
 * same command measures before and after:
 *
 * `./gradlew :core:testDebugUnitTest --tests '*CoreBenchmarks*' -i`
 *
 * Keep the inputs fixed: a change to a fixture invalidates the history.
 */
class CoreBenchmarks {

    // Kept so the JIT cannot throw the work away: an unused result is exactly
    // what Kotlin 2.5 warns about, and here it would also make the numbers lie.
    private var sink: Any? = null

    private fun bench(name: String, runs: Int = 5, warmup: Int = 1, block: () -> Any?) {
        repeat(warmup) { sink = block() }
        val millis = (1..runs).map {
            val start = System.nanoTime()
            sink = block()
            (System.nanoTime() - start) / 1_000_000.0
        }.sorted()
        println(
            "BENCH %-34s median=%8.2f ms  min=%8.2f  max=%8.2f"
                .format(name, millis[millis.size / 2], millis.first(), millis.last()),
        )
    }

    /** 15,296 channels: the size the real panel serves. */
    private fun playlist(channels: Int): ByteArray = buildString {
        append("#EXTM3U url-tvg=\"http://127.0.0.1:8000/guide.xml\"\n")
        for (index in 1..channels) {
            append("#EXTINF:-1 tvg-id=\"ch$index\" tvg-name=\"Channel $index\" ")
            append("tvg-logo=\"http://127.0.0.1:8000/logo/$index.png\" ")
            append("group-title=\"Group ${index % 40}\",Channel $index\n")
            append("http://127.0.0.1:8080/live/user/pass/$index.ts\n")
        }
    }.toByteArray(Charsets.UTF_8)

    @Test
    fun `m3u parse 15k channels`() {
        val payload = playlist(15_296)
        bench("m3u 15k channels") {
            var count = 0
            M3uParser().parse(ByteArrayInputStream(payload)) { count++ }
            count
        }
    }

    /** Two days of guide for 200 channels: what a refresh parses. */
    private fun guide(programmes: Int): ByteArray = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<tv>\n")
        for (channel in 0 until 200) {
            append("<channel id=\"ch$channel\"><display-name>Channel $channel</display-name></channel>\n")
        }
        for (index in 0 until programmes) {
            val startMinute = index % (48 * 60)
            val day = 17 + startMinute / (24 * 60)
            val hour = (startMinute % (24 * 60)) / 60
            val minute = startMinute % 60
            append("<programme start=\"2026-10-${day}T%02d:%02d:00 +0000\" ".format(hour, minute))
            append("stop=\"2026-10-${day}T%02d:%02d:00 +0000\" ".format(hour, minute + 30))
            append("channel=\"ch${index % 200}\">")
            append("<title>Programme $index</title>")
            append("<desc>A synthetic description for benchmark $index</desc>")
            append("</programme>\n")
        }
        append("</tv>")
    }.toByteArray(Charsets.UTF_8)

    @Test
    fun `xmltv parse 40k programmes`() {
        val payload = guide(40_000)
        val windowStart = 1_791_849_600_000L // 2026-10-17T00:00:00Z
        val windowEnd = windowStart + 2 * 24 * 3_600_000L
        bench("xmltv 40k programmes") {
            var count = 0
            XmltvParser(preferredLanguages = emptyList())
                .parse(ByteArrayInputStream(payload), windowStart, windowEnd) { count++ }
            count
        }
    }

    /** 64 published segments: the window of a 256 MB timeshift budget, scaled down. */
    private val segmentBytes = 512 * 1024

    @Test
    fun `timeshift ring publish and playlist`() {
        val segment = ByteArray(segmentBytes)
        bench("timeshift ring 64 segments") {
            val ring = TimeshiftRing(
                budgetBytes = 256L * 1024 * 1024,
                segmentSeconds = 1.0,
            )
            repeat(64) { index ->
                ring.add(
                    TimeshiftSegment(
                        sequence = index.toLong(),
                        name = "seg_$index.ts",
                        bytes = segment.size.toLong(),
                        seconds = 1.0,
                    ),
                )
            }
            repeat(20) { ring.playlist() }
        }
    }

    @Test
    fun `memory segment store 100 segments`() {
        val payload = ByteArray(segmentBytes)
        bench("memory store 100 x 512KB") {
            val store = MemorySegmentStore()
            repeat(100) { store.put("seg_$it.ts", payload) }
            repeat(100) { store.get("seg_$it.ts") }
            store.clear()
        }
    }

    /**
     * The proxy's cut loop: the old version copied every buffered byte three
     * times per segment. Same 32 MB, same 64 KB reads, same 512 KB segments.
     */
    @Test
    fun `segment cut 32 MB, one copy versus three`() {
        val chunk = ByteArray(64 * 1024) { it.toByte() }
        val total = 32 * 1024 * 1024
        val cut = 512 * 1024

        bench("cut 32MB one copy") {
            val cutter = SegmentCutter(cut)
            var checksum = 0
            var written = 0
            while (written < total) {
                cutter.feed(chunk) { checksum += it[0].toInt() }
                written += chunk.size
            }
            cutter.flush { checksum += it[0].toInt() }
            checksum
        }

        bench("cut 32MB triple copy") {
            val pending = java.io.ByteArrayOutputStream()
            var checksum = 0
            var written = 0
            while (written < total) {
                pending.write(chunk)
                written += chunk.size
                while (pending.size() >= cut) {
                    val all = pending.toByteArray()
                    checksum += all.copyOfRange(0, cut)[0].toInt()
                    pending.reset()
                    pending.write(all, cut, all.size - cut)
                }
            }
            checksum
        }
    }
}
