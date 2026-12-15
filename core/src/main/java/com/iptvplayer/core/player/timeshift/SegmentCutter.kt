package com.iptvplayer.core.player.timeshift

import java.io.ByteArrayOutputStream

/** One emitted chunk: the bytes and how much transport time they cover. */
internal data class CutSegment(val bytes: ByteArray, val seconds: Double)

/**
 * Cuts a live MPEG-TS stream on random-access boundaries.
 *
 * A cut that only respects 188-byte packets still starts a segment in the
 * middle of a GOP: seeking to it shows artefacts until the next keyframe, and a
 * sprayed-through bitrate estimate makes the HLS `EXTINF` lie. This cutter
 * follows PAT/PMT to find the video PID, watches the video PES for the first
 * IDR (H.264) or IRAP (HEVC) sample, and only cuts before such a sample once
 * the PTS delta since the current segment's first keyframe reaches the target.
 *
 * Each cut segment is prefixed with the last PAT and PMT packets, so it is
 * independently decodable even if the stream repeats its tables elsewhere.
 * Streams that are not MPEG-TS (or a partial probe that never syncs) fall back
 * to fixed-size byte cuts so the proxy still works for unusual upstreams.
 */
internal class SegmentCutter(
    private val targetSeconds: Double = DEFAULT_TARGET_SECONDS,
    private val fallbackBytes: Int = DEFAULT_FALLBACK_BYTES,
) {
    init {
        require(targetSeconds > 0) { "A segment target needs a positive duration" }
        require(fallbackBytes > 0) { "A fallback segment needs a positive size" }
    }

    private enum class Mode { Undecided, Ts, Fallback }

    private enum class VideoCodec { None, H264, Hevc }

    private var mode = Mode.Undecided
    private val probe = ByteArrayOutputStream()

    // Raw MPEG-TS packet assembly.
    private val packet = ByteArray(TS_PACKET_BYTES)
    private var packetFill = 0

    // Fixed-size fallback (non-TS streams).
    private var fallbackBuffer = ByteArray(fallbackBytes)
    private var fallbackSize = 0

    // Program tables and the video elementary stream they describe.
    private var pmtPid = -1
    private var videoPid = -1
    private var videoCodec = VideoCodec.None
    private var patPacket: ByteArray? = null
    private var pmtPacket: ByteArray? = null
    private val patCc = intArrayOf(0)
    private val pmtCc = intArrayOf(0)

    // The segment being assembled.
    private val segment = ByteArrayOutputStream(INITIAL_SEGMENT_BUFFER)
    private var segmentStarted = false
    private var segmentStartPts: Long? = null
    private var lastVideoPts: Long? = null

    // A video PES is held until its first slice NAL says whether it is a
    // keyframe: its PES start is the cut point, but the IDR header may only
    // arrive a few packets later.
    private class PendingPes(val nal: NalScanner) {
        val packets = ArrayList<ByteArray>()
        var pts: Long? = null
        var resolved = false
        var keyframe = false
    }

    private var pending: PendingPes? = null

    /**
     * Feeds [length] bytes of [chunk], emitting segments as cuts are reached.
     */
    fun feed(chunk: ByteArray, length: Int = chunk.size, onSegment: (CutSegment) -> Unit) {
        var offset = 0
        while (offset < length) {
            when (mode) {
                Mode.Undecided -> {
                    val need = TS_PROBE_BYTES - probe.size()
                    val take = minOf(need, length - offset)
                    probe.write(chunk, offset, take)
                    offset += take
                    if (probe.size() >= TS_PROBE_BYTES) decideMode(onSegment, final = false)
                }
                Mode.Ts -> {
                    val need = TS_PACKET_BYTES - packetFill
                    val take = minOf(need, length - offset)
                    System.arraycopy(chunk, offset, packet, packetFill, take)
                    packetFill += take
                    offset += take
                    if (packetFill == TS_PACKET_BYTES) {
                        processingPacket(packet, onSegment)
                        packetFill = 0
                    }
                }
                Mode.Fallback -> {
                    val need = fallbackBytes - fallbackSize
                    val take = minOf(need, length - offset)
                    System.arraycopy(chunk, offset, fallbackBuffer, fallbackSize, take)
                    fallbackSize += take
                    offset += take
                    if (fallbackSize == fallbackBytes) {
                        onSegment(CutSegment(fallbackBuffer, estimateSeconds(fallbackBytes)))
                        fallbackBuffer = ByteArray(fallbackBytes)
                        fallbackSize = 0
                    }
                }
            }
        }
    }

    /** Emits whatever is still buffered, if any, and ends the stream. */
    fun flush(onSegment: (CutSegment) -> Unit) {
        if (mode == Mode.Undecided) {
            decideMode(onSegment, final = true)
        }
        when (mode) {
            Mode.Fallback -> {
                if (fallbackSize > 0) {
                    onSegment(CutSegment(fallbackBuffer.copyOf(fallbackSize), estimateSeconds(fallbackSize)))
                    fallbackSize = 0
                }
            }
            Mode.Ts -> {
                flushPendingAsNonKeyframe()
                if (segmentStarted && segment.size() > 0) {
                    val bytes = segment.toByteArray()
                    val delta = deltaSeconds(segmentStartPts, lastVideoPts)
                    val seconds = if (delta != null && delta > MIN_DURATION_SECONDS) delta else estimateSeconds(bytes.size)
                    onSegment(CutSegment(bytes, seconds))
                }
                resetSegment()
                packetFill = 0
            }
            Mode.Undecided -> Unit
        }
    }

    private fun decideMode(onSegment: (CutSegment) -> Unit, final: Boolean) {
        val bytes = probe.toByteArray()
        val syncOffset = findTsOffset(bytes, final)
        if (syncOffset >= 0) {
            mode = Mode.Ts
            probe.reset()
            var offset = syncOffset
            while (offset < bytes.size) {
                val take = minOf(TS_PACKET_BYTES - packetFill, bytes.size - offset)
                System.arraycopy(bytes, offset, packet, packetFill, take)
                packetFill += take
                offset += take
                if (packetFill == TS_PACKET_BYTES) {
                    processingPacket(packet, onSegment)
                    packetFill = 0
                }
            }
        } else {
            mode = Mode.Fallback
            probe.reset()
            var offset = 0
            while (offset < bytes.size) {
                val take = minOf(fallbackBytes - fallbackSize, bytes.size - offset)
                System.arraycopy(bytes, offset, fallbackBuffer, fallbackSize, take)
                fallbackSize += take
                offset += take
                if (fallbackSize == fallbackBytes) {
                    onSegment(CutSegment(fallbackBuffer, estimateSeconds(fallbackBytes)))
                    fallbackBuffer = ByteArray(fallbackBytes)
                    fallbackSize = 0
                }
            }
        }
    }

    /** Packet sync at [offset] and at [offset] + 188, or -1 when this is not TS. */
    private fun findTsOffset(bytes: ByteArray, final: Boolean): Int {
        val limit = minOf(TS_PACKET_BYTES, bytes.size)
        for (offset in 0 until limit) {
            if (bytes[offset] != TS_SYNC_BYTE) continue
            val next = offset + TS_PACKET_BYTES
            if (next < bytes.size) {
                if (bytes[next] == TS_SYNC_BYTE) return offset
            } else if (final) {
                // Too short for a second packet: accept only a clean start.
                return offset
            }
        }
        return -1
    }

    private fun processingPacket(packet: ByteArray, onSegment: (CutSegment) -> Unit) {
        if (packet[0] != TS_SYNC_BYTE) return
        val pusi = (packet[1].toInt() and 0x40) != 0
        val pid = ((packet[1].toInt() and 0x1F) shl 8) or (packet[2].toInt() and 0xFF)
        val payloadStart = payloadStart(packet)
        if (payloadStart >= TS_PACKET_BYTES) return

        when {
            pid == PAT_PID && pusi -> parsePat(packet, payloadStart)
            pid == pmtPid && pmtPid > 0 && pusi -> parsePmt(packet, payloadStart)
        }

        if (pid == videoPid && videoPid > 0) {
            if (pusi) {
                flushPendingAsNonKeyframe()
                val scanner = NalScanner(videoCodec)
                val next = PendingPes(scanner)
                next.packets.add(packet.copyOf())
                val esStart = parsePes(packet, payloadStart, next)
                scanNal(next, packet, esStart)
                pending = next
                if (next.resolved) resolvePending(next, onSegment)
            } else {
                val current = pending
                if (current != null) {
                    current.packets.add(packet.copyOf())
                    if (!current.resolved) {
                        scanNal(current, packet, payloadStart)
                        if (current.resolved) resolvePending(current, onSegment)
                    }
                } else if (segmentStarted) {
                    segment.write(packet)
                }
            }
        } else {
            val current = pending
            if (current != null) current.packets.add(packet.copyOf())
            else if (segmentStarted) segment.write(packet)
        }
    }

    private fun scanNal(pending: PendingPes, packet: ByteArray, start: Int) {
        if (start >= TS_PACKET_BYTES) return
        pending.nal.feed(packet, start, TS_PACKET_BYTES)
        if (pending.nal.resolved) {
            pending.resolved = true
            pending.keyframe = pending.nal.keyframe
        }
    }

    private fun resolvePending(resolved: PendingPes, onSegment: (CutSegment) -> Unit) {
        if (pending === resolved) pending = null
        val pts = resolved.pts
        if (resolved.keyframe) {
            val hasActive = segmentStarted && segment.size() > 0
            if (hasActive) {
                val delta = deltaSeconds(segmentStartPts, pts)
                val largeEnough = delta != null && delta >= targetSeconds - DURATION_EPSILON
                val discontinuity = delta == null
                if (largeEnough || discontinuity || segment.size() >= MAX_SEGMENT_BYTES) {
                    val bytes = segment.toByteArray()
                    val seconds = if (delta != null && delta > MIN_DURATION_SECONDS) delta else estimateSeconds(bytes.size)
                    onSegment(CutSegment(bytes, seconds))
                    startNewSegment()
                    appendPending(resolved)
                    segmentStartPts = pts
                } else {
                    appendPending(resolved)
                }
            } else {
                resetSegment()
                startNewSegment()
                appendPending(resolved)
                segmentStartPts = pts
            }
            lastVideoPts = pts
        } else {
            if (segmentStarted) appendPending(resolved)
            pts?.let { lastVideoPts = it }
        }
    }

    private fun flushPendingAsNonKeyframe() {
        val current = pending ?: return
        pending = null
        if (segmentStarted) appendPending(current)
        current.pts?.let { lastVideoPts = it }
    }

    private fun appendPending(segmentPending: PendingPes) {
        segmentPending.packets.forEach { segment.write(it) }
    }

    private fun startNewSegment() {
        resetSegment()
        segmentStarted = true
        val pat = patPacket
        val pmt = pmtPacket
        if (pat != null && pmt != null && videoPid > 0) {
            segment.write(withContinuity(pat, patCc))
            segment.write(withContinuity(pmt, pmtCc))
        }
    }

    private fun resetSegment() {
        segment.reset()
        segmentStarted = false
        segmentStartPts = null
    }

    private fun withContinuity(raw: ByteArray, counter: IntArray): ByteArray {
        val copy = raw.copyOf()
        val cc = counter[0] and 0x0F
        copy[3] = ((copy[3].toInt() and 0xF0) or cc).toByte()
        counter[0] = (cc + 1) and 0x0F
        return copy
    }

    private fun payloadStart(packet: ByteArray): Int {
        val afc = (packet[3].toInt() shr 4) and 0x03
        if (afc == 0 || afc and 0x01 == 0) return TS_PACKET_BYTES
        if (afc and 0x02 != 0) {
            val length = packet[4].toInt() and 0xFF
            return (5 + length).coerceAtMost(TS_PACKET_BYTES)
        }
        return 4
    }

    private fun parsePat(packet: ByteArray, payloadStart: Int) {
        val pointer = packet[payloadStart].toInt() and 0xFF
        val section = payloadStart + 1 + pointer
        if (section + 8 > TS_PACKET_BYTES) return
        if ((packet[section].toInt() and 0xFF) != 0x00) return
        val sectionLength = ((packet[section + 1].toInt() and 0x0F) shl 8) or
            (packet[section + 2].toInt() and 0xFF)
        if (sectionLength < 9) return
        val end = section + 3 + sectionLength - 4
        if (end > TS_PACKET_BYTES) return
        var offset = section + 8
        var found = -1
        while (offset + 4 <= end) {
            val program = ((packet[offset].toInt() and 0xFF) shl 8) or
                (packet[offset + 1].toInt() and 0xFF)
            val pid = ((packet[offset + 2].toInt() and 0x1F) shl 8) or
                (packet[offset + 3].toInt() and 0xFF)
            if (program != 0) {
                found = pid
                break
            }
            offset += 4
        }
        if (found > 0) {
            pmtPid = found
            patPacket = packet.copyOf()
            patCc[0] = packet[3].toInt() and 0x0F
        }
    }

    private fun parsePmt(packet: ByteArray, payloadStart: Int) {
        val pointer = packet[payloadStart].toInt() and 0xFF
        val section = payloadStart + 1 + pointer
        if (section + 12 > TS_PACKET_BYTES) return
        if ((packet[section].toInt() and 0xFF) != 0x02) return
        val sectionLength = ((packet[section + 1].toInt() and 0x0F) shl 8) or
            (packet[section + 2].toInt() and 0xFF)
        if (sectionLength < 13) return
        val end = section + 3 + sectionLength - 4
        if (end > TS_PACKET_BYTES) return
        val programInfoLength = ((packet[section + 10].toInt() and 0x0F) shl 8) or
            (packet[section + 11].toInt() and 0xFF)
        var offset = section + 12 + programInfoLength
        var foundPid = -1
        var foundCodec = VideoCodec.None
        while (offset + 5 <= end) {
            val streamType = packet[offset].toInt() and 0xFF
            val pid = ((packet[offset + 1].toInt() and 0x1F) shl 8) or
                (packet[offset + 2].toInt() and 0xFF)
            val esInfoLength = ((packet[offset + 3].toInt() and 0x0F) shl 8) or
                (packet[offset + 4].toInt() and 0xFF)
            if (foundCodec == VideoCodec.None) {
                val codec = when (streamType) {
                    STREAM_TYPE_H264 -> VideoCodec.H264
                    STREAM_TYPE_HEVC -> VideoCodec.Hevc
                    else -> VideoCodec.None
                }
                if (codec != VideoCodec.None) {
                    foundCodec = codec
                    foundPid = pid
                }
            }
            offset += 5 + esInfoLength
        }
        if (foundPid > 0) {
            videoPid = foundPid
            videoCodec = foundCodec
            pmtPacket = packet.copyOf()
            pmtCc[0] = packet[3].toInt() and 0x0F
        }
    }

    /** Parses the PES header at [payloadStart] and returns where ES bytes begin. */
    private fun parsePes(packet: ByteArray, payloadStart: Int, pending: PendingPes): Int {
        if (payloadStart + 9 > TS_PACKET_BYTES) return TS_PACKET_BYTES
        val isPes = packet[payloadStart] == 0.toByte() &&
            packet[payloadStart + 1] == 0.toByte() &&
            packet[payloadStart + 2] == 1.toByte()
        if (!isPes) return payloadStart
        val flags = packet[payloadStart + 7].toInt() and 0xFF
        val headerLength = packet[payloadStart + 8].toInt() and 0xFF
        if (flags and 0x80 != 0 && payloadStart + 14 <= TS_PACKET_BYTES) {
            pending.pts = parsePts(packet, payloadStart + 9)
        }
        val esStart = payloadStart + 9 + headerLength
        return if (esStart in payloadStart..TS_PACKET_BYTES) esStart else TS_PACKET_BYTES
    }

    private fun parsePts(bytes: ByteArray, at: Int): Long {
        val b0 = bytes[at].toInt() and 0xFF
        val b1 = bytes[at + 1].toInt() and 0xFF
        val b2 = bytes[at + 2].toInt() and 0xFF
        val b3 = bytes[at + 3].toInt() and 0xFF
        val b4 = bytes[at + 4].toInt() and 0xFF
        return (((b0 shr 1) and 0x07).toLong() shl 30) or
            (b1.toLong() shl 22) or
            (((b2 shr 1) and 0x7F).toLong() shl 15) or
            (b3.toLong() shl 7) or
            ((b4 shr 1) and 0x7F).toLong()
    }

    private fun deltaSeconds(start: Long?, end: Long?): Double? {
        if (start == null || end == null) return null
        val raw = (end - start) and PTS_MASK
        val seconds = raw / PTS_HZ
        return if (seconds <= MAX_DURATION_SECONDS) seconds else null
    }

    private fun estimateSeconds(bytes: Int): Double =
        (bytes / FALLBACK_BYTES_PER_SECOND).coerceAtLeast(MIN_DURATION_SECONDS)

    private class NalScanner(private val codec: VideoCodec) {
        private var zeros = 0
        private var awaiting = 0
        private var first = 0

        var resolved = false
            private set
        var keyframe = false
            private set

        fun feed(data: ByteArray, start: Int, endExclusive: Int) {
            if (resolved) return
            var index = start
            while (index < endExclusive && !resolved) {
                val b = data[index].toInt() and 0xFF
                when {
                    awaiting > 0 && codec == VideoCodec.H264 -> {
                        classify(b and 0x1F)
                        awaiting = 0
                        zeros = 0
                    }
                    awaiting == 2 && codec == VideoCodec.Hevc -> {
                        first = b
                        awaiting = 1
                        zeros = 0
                    }
                    awaiting == 1 && codec == VideoCodec.Hevc -> {
                        classify(((first shr 1) and 0x3F))
                        awaiting = 0
                        zeros = 0
                    }
                    awaiting > 0 -> {
                        awaiting = 0
                        zeros = 0
                    }
                    b == 0 -> zeros++
                    b == 1 && zeros >= 2 -> {
                        awaiting = if (codec == VideoCodec.Hevc) 2 else 1
                        zeros = 0
                    }
                    else -> zeros = 0
                }
                index++
            }
        }

        private fun classify(type: Int) {
            when (codec) {
                VideoCodec.H264 -> if (type in 1..5) {
                    resolved = true
                    keyframe = type == 5
                }
                VideoCodec.Hevc -> if (type in 0..31) {
                    resolved = true
                    keyframe = type in 16..23
                }
                VideoCodec.None -> resolved = true
            }
        }
    }

    companion object {
        const val TS_PACKET_BYTES = 188
        private const val TS_SYNC_BYTE: Byte = 0x47
        private const val PAT_PID = 0
        private const val STREAM_TYPE_H264 = 0x1B
        private const val STREAM_TYPE_HEVC = 0x24
        private const val TS_PROBE_BYTES = TS_PACKET_BYTES * 2

        const val DEFAULT_TARGET_SECONDS = 2.0
        const val DEFAULT_FALLBACK_BYTES = 512 * 1024

        private const val INITIAL_SEGMENT_BUFFER = 256 * 1024
        private const val MAX_SEGMENT_BYTES = 32 * 1024 * 1024
        private const val PTS_HZ = 90_000.0
        private const val PTS_MASK = 0x1FFFFFFFFL
        private const val MAX_DURATION_SECONDS = 60.0
        private const val MIN_DURATION_SECONDS = 0.04
        private const val DURATION_EPSILON = 0.000_001
        private const val FALLBACK_BYTES_PER_SECOND = 500_000.0
    }
}
