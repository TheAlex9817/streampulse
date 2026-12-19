package com.iptvplayer.core.player.timeshift

import java.io.ByteArrayOutputStream
import java.lang.management.ManagementFactory
import java.util.zip.CRC32
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A/B/C benchmark for the isolated SegmentCutter candidates.
 *
 * The allocation benchmark uses only the cutter's original API, so that part
 * compiles against the baseline and against every candidate. The accounting
 * and transactional-failure tests below use candidate-only internal accessors
 * (maxBufferedBytes, segmentBytes, pendingBytes, totalRetainedCapacityBytes).
 * Inputs are ordinary valid synthetic H264/HEVC streams (early-resolving small
 * PES and a delayed slice header with interleaved audio), never malformed data.
 *
 * Each scenario reports per-thread allocated bytes (when the JVM exposes
 * them), elapsed nanoseconds, and an output fingerprint (segment count,
 * checksum, summed EXTINF and PTS hash) so variants can be compared for
 * parity, not just speed. No conclusion is drawn from GC heap snapshots.
 */
class SegmentCutterAllocationTest {

    private data class Scenario(val name: String, val input: ByteArray)

    private data class Run(
        val allocated: Long,
        val elapsedNs: Long,
        val segments: Int,
        val checksum: Long,
        val seconds: Double,
        val ptsHash: Long,
    )

    private class Cc(var video: Int = 0, var audio: Int = 0)

    private val threadBean = ManagementFactory.getThreadMXBean()
    private val allocationBean = threadBean as? com.sun.management.ThreadMXBean
    private val allocationSupported =
        allocationBean?.isThreadAllocatedMemorySupported == true

    @Test
    fun `allocation benchmark`() {
        val variant = System.getenv("SEGMENTCUTTER_VARIANT") ?: "unknown"
        val scenarios = listOf(
            Scenario("h264-early", earlyStream(TsFixture.Codec.H264)),
            Scenario("hevc-early", earlyStream(TsFixture.Codec.HEVC)),
            Scenario("h264-delayed", delayedStream(TsFixture.Codec.H264)),
            Scenario("hevc-delayed", delayedStream(TsFixture.Codec.HEVC)),
        )

        println("BENCH variant=$variant threadAllocationSupported=$allocationSupported")
        scenarios.forEach { scenario ->
            val runs = measure(scenario)
            val first = runs.first()
            val allocated = runs.map { it.allocated }
            val elapsed = runs.map { it.elapsedNs }

            assertTrue("${scenario.name}: no segment emitted", first.segments > 0)
            assertTrue("${scenario.name}: no duration", first.seconds > 0.0)
            runs.forEach { run ->
                assertEquals("${scenario.name}: output differs between runs", first.checksum, run.checksum)
                assertEquals("${scenario.name}: PTS differs between runs", first.ptsHash, run.ptsHash)
                assertEquals("${scenario.name}: segment count differs between runs", first.segments, run.segments)
            }

            println(
                "BENCH variant=$variant scenario=${scenario.name} " +
                    "allocatedMedian=${median(allocated)} allocatedVariance=${variance(allocated)} " +
                    "elapsedMedianNs=${median(elapsed)} elapsedVariance=${variance(elapsed)} " +
                    "segments=${first.segments} checksum=${first.checksum} " +
                    "seconds=${"%.3f".format(java.util.Locale.US, first.seconds)} ptsHash=${first.ptsHash}",
            )
        }
    }

    private fun measure(scenario: Scenario, warmups: Int = 2, runs: Int = 5): List<Run> {
        repeat(warmups) { runOnce(scenario.input) }
        return (0 until runs).map {
            val before = allocatedBytes()
            val start = System.nanoTime()
            val result = runOnce(scenario.input)
            val elapsed = System.nanoTime() - start
            val after = allocatedBytes()
            result.copy(
                allocated = if (before >= 0 && after >= 0) after - before else -1,
                elapsedNs = elapsed,
            )
        }
    }

    private fun allocatedBytes(): Long {
        if (!allocationSupported) return -1
        return allocationBean!!.getThreadAllocatedBytes(Thread.currentThread().id)
    }

    private fun runOnce(input: ByteArray): Run {
        val cutter = SegmentCutter(targetSeconds = 2.0)
        var segments = 0
        var seconds = 0.0
        var checksum = 0L
        var ptsHash = 0L
        val crc = CRC32()

        fun record(cut: CutSegment) {
            segments++
            seconds += cut.seconds
            crc.reset()
            crc.update(cut.bytes)
            checksum = checksum * 31 + crc.value
            ptsHash = ptsHash * 31 + TsFixture.packetPts(cut.bytes, 2)
        }

        cutter.feed(input, input.size) { record(it) }
        cutter.flush { record(it) }
        return Run(allocated = 0, elapsedNs = 0, segments = segments, checksum = checksum, seconds = seconds, ptsHash = ptsHash)
    }

    // --- Transactional failure (A2) ------------------------------------------

    @Test
    fun `an overflow before a new PES leaves the pending bytes in place`() {
        val budget = 4_096
        val cutter = SegmentCutter(maxBufferedBytes = budget)
        cutter.feedHeader()
        cutter.feedKeyframe(pts = 0, cc = 0) {}
        cutter.feedPacket(unresolvedPesStart(cc = 1))

        var cc = 2
        while (cutter.bufferedBytes() + 188 <= budget) {
            cutter.feedPacket(fillerPacket(TsFixture.VIDEO_PID, cc))
            cc = (cc + 1) and 0x0F
        }
        val segmentBefore = cutter.segmentBytes()
        val pendingBefore = cutter.pendingBytes()
        assertTrue("the probe must leave pending bytes", pendingBefore > 0)

        val failure = runCatching { cutter.feedPacket(unresolvedPesStart(cc)) }.exceptionOrNull()

        assertTrue("expected a budget failure, got $failure", failure is SegmentBudgetExceeded)
        assertEquals("the active segment must not change", segmentBefore, cutter.segmentBytes())
        assertEquals("the pending PES must not be moved", pendingBefore, cutter.pendingBytes())
    }

    @Test
    fun `an overflow at the first keyframe start does not start the segment`() {
        val cutter = SegmentCutter(maxBufferedBytes = 1_000)
        cutter.feedHeader()

        val failure = runCatching { cutter.feedKeyframe(pts = 0, cc = 0, splitNal = true) {} }.exceptionOrNull()

        assertTrue("expected a budget failure, got $failure", failure is SegmentBudgetExceeded)
        assertEquals("no segment may have been started", 0L, cutter.segmentBytes())
        assertEquals(376L, cutter.pendingBytes())

        // A continuation still belongs to the pending PES, not to a segment
        // that the failed start would have created.
        cutter.feedPacket(fillerPacket(TsFixture.VIDEO_PID, cc = 5))
        assertEquals("no segment may have been started", 0L, cutter.segmentBytes())
        assertEquals(564L, cutter.pendingBytes())
    }

    // --- Honest retention accounting (A1) ------------------------------------

    @Test
    fun `true retained capacity stays within the documented slack`() {
        val budget = 1024 * 1024
        val cutter = SegmentCutter(maxBufferedBytes = budget)
        cutter.feedHeader()
        cutter.feedKeyframe(pts = 0, cc = 0) {}

        var cc = 1
        while (cutter.bufferedBytes() + 2 * 188 <= budget) {
            cutter.feedPacket(fillerPacket(TsFixture.VIDEO_PID, cc))
            cc = (cc + 1) and 0x0F
        }
        val atBoundary = cutter.totalRetainedCapacityBytes()
        assertTrue(
            "steady retention $atBoundary must stay within budget + 1 MiB",
            atBoundary <= budget + 1024 * 1024,
        )

        cutter.feedKeyframe(pts = 180_000, cc = cc) {}
        val afterCut = cutter.totalRetainedCapacityBytes()
        assertTrue(
            "steady retention $afterCut must stay within budget + 1 MiB",
            afterCut <= budget + 1024 * 1024,
        )
        assertTrue("a cut must release capacity: $afterCut vs $atBoundary", afterCut < atBoundary)

        cutter.feedPacket(unresolvedPesStart(cc = cc))
        cutter.feedPacket(fillerPacket(TsFixture.VIDEO_PID, cc = (cc + 1) and 0x0F))
        val withPending = cutter.totalRetainedCapacityBytes()
        assertTrue(
            "steady retention $withPending must stay within budget + 1 MiB",
            withPending <= budget + 1024 * 1024,
        )

        cutter.flush {}
        val afterFlush = cutter.totalRetainedCapacityBytes()
        assertTrue(
            "steady retention $afterFlush must stay within budget + 1 MiB",
            afterFlush <= budget + 1024 * 1024,
        )
        assertTrue("after flush only fixed scratch remains: $afterFlush", afterFlush < 1024 * 1024)
    }

    // --- Ordinary valid synthetic streams ------------------------------------

    /** Small PES that resolves on its first packet, keyframe every 4 frames. */
    private fun earlyStream(codec: TsFixture.Codec): ByteArray {
        val frames = (0 until 2_000).map { index ->
            TsFixture.Frame(pts = index * 22_500L, keyframe = index % 4 == 0)
        }
        return TsFixture.stream(frames, codec)
    }

    /**
     * A slice header split over several video packets, with audio packets
     * interleaved, so the PES stays pending until its last packet.
     */
    private fun delayedStream(codec: TsFixture.Codec): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(TsFixture.patPacket(0))
        out.write(TsFixture.pmtPacket(codec.streamType, 0))
        val cc = Cc()
        var pts = 0L
        repeat(400) { index ->
            pts += 90_000
            delayedPesPackets(codec, pts, keyframe = index % 5 == 0, cc).forEach { out.write(it) }
        }
        return out.toByteArray()
    }

    private fun delayedPesPackets(
        codec: TsFixture.Codec,
        pts: Long,
        keyframe: Boolean,
        cc: Cc,
        videoContinuations: Int = 6,
    ): List<ByteArray> {
        val packets = ArrayList<ByteArray>()
        val header = ByteArray(14)
        header[0] = 0
        header[1] = 0
        header[2] = 1
        header[3] = 0xE0.toByte()
        header[6] = 0x80.toByte()
        header[7] = 0x80.toByte()
        header[8] = 5
        writePts(header, 9, pts)

        val first = ByteArray(184) { 0xFF.toByte() }
        header.copyInto(first, 0)
        var at = header.size
        val aud = if (codec == TsFixture.Codec.H264) {
            byteArrayOf(0, 0, 0, 1, 0x09, 0xF0.toByte())
        } else {
            byteArrayOf(0, 0, 0, 1, 0x46, 0x01)
        }
        aud.copyInto(first, at)
        at += aud.size
        first[at] = 0x55 // ordinary payload after the AUD
        packets += TsFixture.packet(TsFixture.VIDEO_PID, pusi = true, payload = first, cc = cc.video)
        cc.video = (cc.video + 1) and 0x0F

        repeat(videoContinuations) {
            packets += TsFixture.packet(
                TsFixture.VIDEO_PID,
                pusi = false,
                payload = ByteArray(184) { 0x55 },
                cc = cc.video,
            )
            cc.video = (cc.video + 1) and 0x0F
            packets += TsFixture.packet(
                AUDIO_PID,
                pusi = false,
                payload = ByteArray(184) { 0x33 },
                cc = cc.audio,
            )
            cc.audio = (cc.audio + 1) and 0x0F
        }

        // The slice start code and NAL type complete here, in one packet.
        val last = ByteArray(184) { 0x22 }
        last[0] = 0
        last[1] = 0
        last[2] = 1
        if (codec == TsFixture.Codec.H264) {
            last[3] = if (keyframe) 0x65 else 0x41
        } else {
            last[3] = if (keyframe) 0x26 else 0x02
            last[4] = 0x01
        }
        packets += TsFixture.packet(TsFixture.VIDEO_PID, pusi = false, payload = last, cc = cc.video)
        cc.video = (cc.video + 1) and 0x0F
        return packets
    }

    private fun writePts(out: ByteArray, at: Int, pts: Long) {
        val p = pts and 0x1FFFFFFFFL
        out[at] = ((((p shr 30) and 0x07) shl 1) or 0x21).toByte()
        out[at + 1] = ((p shr 22) and 0xFF).toByte()
        out[at + 2] = ((((p shr 15) and 0x7F) shl 1) or 0x01).toByte()
        out[at + 3] = ((p shr 7) and 0xFF).toByte()
        out[at + 4] = (((p and 0x7F) shl 1) or 0x01).toByte()
    }

    // --- Cutter probe helpers ------------------------------------------------

    private val filler = ByteArray(184) { 0xFF.toByte() }

    private fun SegmentCutter.feedPacket(packet: ByteArray, onSegment: (CutSegment) -> Unit = {}) {
        feed(packet, packet.size, onSegment)
    }

    private fun SegmentCutter.feedHeader() {
        feedPacket(TsFixture.patPacket(0))
        feedPacket(TsFixture.pmtPacket(TsFixture.Codec.H264.streamType, 0))
    }

    private fun SegmentCutter.feedKeyframe(
        pts: Long,
        cc: Int,
        splitNal: Boolean = false,
        onSegment: (CutSegment) -> Unit,
    ) {
        val frame = TsFixture.Frame(pts = pts, keyframe = true, splitNal = splitNal)
        TsFixture.pesPackets(frame, TsFixture.Codec.H264, cc).forEach { feedPacket(it, onSegment) }
    }

    private fun fillerPacket(pid: Int, cc: Int): ByteArray =
        TsFixture.packet(pid, pusi = false, payload = filler, cc = cc)

    /** Video PES start whose elementary stream never yields a slice NAL. */
    private fun unresolvedPesStart(cc: Int): ByteArray {
        val payload = ByteArray(184) { 0xFF.toByte() }
        payload[0] = 0
        payload[1] = 0
        payload[2] = 1
        payload[3] = 0xE0.toByte()
        payload[6] = 0x80.toByte()
        return TsFixture.packet(TsFixture.VIDEO_PID, pusi = true, payload = payload, cc = cc)
    }

    private fun median(values: List<Long>): Long {
        val sorted = values.sorted()
        return sorted[sorted.size / 2]
    }

    /** Sample variance with the n-1 denominator. */
    private fun variance(values: List<Long>): Double {
        if (values.size < 2) return 0.0
        val mean = values.average()
        return values.sumOf { (it - mean) * (it - mean) } / (values.size - 1)
    }

    private companion object {
        const val AUDIO_PID = 0x1F0
    }
}
