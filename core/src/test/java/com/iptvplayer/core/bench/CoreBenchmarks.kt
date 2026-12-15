package com.iptvplayer.core.bench

import com.iptvplayer.core.data.parser.Enigma2Parser
import com.iptvplayer.core.data.parser.M3uParser
import com.iptvplayer.core.data.parser.XmltvParser
import com.iptvplayer.core.player.ChannelQuality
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

    private fun bench(name: String, runs: Int = Bench.RUNS, warmup: Int = Bench.WARMUP, block: () -> Any?) {
        Bench.measure(name, runs = runs, warmup = warmup, block = block)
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

    @Test
    fun `xmltv timestamp parse 100k`() {
        val sample = "20261017183000 +0200"
        bench("xmltv parseXmltvTime 100k") {
            var total = 0L
            repeat(100_000) { total += XmltvParser.parseXmltvTime(sample) }
            total
        }
    }

    /** 15,296 channel entries with punctuation-heavy names, as real providers send. */
    private fun qualityNames(count: Int): Array<String> = Array(count) { index ->
        when (index % 8) {
            0 -> "Sports $index | 4K"
            1 -> "News $index (FHD)"
            2 -> "Cinema $index HD"
            3 -> "Kids $index.sd"
            4 -> "Docs $index/720p"
            5 -> "Music $index"
            6 -> "Local $index 1080"
            else -> "HDR Channel-${index}-UHD"
        }
    }

    @Test
    fun `quality estimate 20k names`() {
        val names = qualityNames(20_000)
        bench("quality estimate 20k names") {
            var total = 0
            names.forEach { if (ChannelQuality.estimate(it) != null) total++ }
            total
        }
    }

    /** 15,296 percent-encoded Enigma2 service entries. */
    private fun bouquet(channels: Int): ByteArray = buildString {
        append("#NAME Favourites (TV)\n")
        for (index in 1..channels) {
            append("#SERVICE 1:0:0:0:0:0:0:0:0:0:http%3a//127.0.0.1:8080/live/u/p/caf%c3%a9-$index.ts:Channel $index\n")
        }
    }.toByteArray(Charsets.UTF_8)

    @Test
    fun `enigma2 parse 15k services`() {
        val payload = bouquet(15_296)
        bench("enigma2 15k services") {
            var count = 0
            Enigma2Parser.parse(ByteArrayInputStream(payload)) { count++ }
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
            val cutter = SegmentCutter(fallbackBytes = cut)
            var checksum = 0
            var written = 0
            while (written < total) {
                cutter.feed(chunk) { checksum += it.bytes[0].toInt() }
                written += chunk.size
            }
            cutter.flush { checksum += it.bytes[0].toInt() }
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
