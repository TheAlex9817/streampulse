package com.iptvplayer.core.player.timeshift

import java.io.ByteArrayOutputStream
import java.io.IOException

/** One emitted chunk: the bytes and how much transport time they cover. */
internal data class CutSegment(val bytes: ByteArray, val seconds: Double)

/**
 * The aggregate segment+pending buffer would exceed the cutter's budget.
 *
 * It is an [IOException] on purpose: the caller already treats a failed
 * upstream read as a failed window, and this is the same situation with a
 * local cause. Nothing partial is published.
 */
internal class SegmentBudgetExceeded(val maxBytes: Int) : IOException(
    "SegmentCutter buffer exceeded its $maxBytes-byte budget",
)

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
    /**
     * Hard ceiling for the media payload the cutter retains: the segment
     * being assembled, the PES held for keyframe detection and the copied
     * PAT/PMT. It is checked before a packet is retained.
     *
     * It does not cover the fixed scratch every instance keeps: the 512 KiB
     * fallback buffer, the probe (at most 752 B reserved), the 188-byte packet
     * assembly array, continuity counters and up to one 64 KiB chunk of
     * rounding per buffer plus the idle pending chunk. Total steady retention
     * therefore stays below maxBufferedBytes + 1 MiB. A cut or a pending move
     * transiently duplicates what it emits or moves, so the transient peak
     * stays below 2 * maxBufferedBytes + 1 MiB.
     */
    private val maxBufferedBytes: Int = MAX_SEGMENT_BYTES,
) {
    init {
        require(targetSeconds > 0) { "A segment target needs a positive duration" }
        require(fallbackBytes > 0) { "A fallback segment needs a positive size" }
        require(maxBufferedBytes > TS_PACKET_BYTES) { "A segment budget needs room for one TS packet" }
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

    // The segment being assembled. Chunked so a cut releases the memory
    // instead of pinning a power-of-two buffer several times the logical size.
    private var segment = ChunkedBuffer()
    private var segmentStarted = false
    private var segmentStartPts: Long? = null
    private var lastVideoPts: Long? = null

    // A video PES is held until its first slice NAL says whether it is a
    // keyframe: its PES start is the cut point, but the IDR header may only
    // arrive a few packets later. One byte buffer, not one object per packet.
    private class PendingPes(val nal: NalScanner) {
        var pts: Long? = null
        var resolved = false
        var keyframe = false
    }

    private var pending: PendingPes? = null

    // Shared by every PendingPes: a resolved PES leaves one chunk behind and
    // the next PES reuses it, so the common early-resolving PES allocates no
    // 64 KiB chunk at all. resetReusable drops the rest, so a large PES never
    // pins its peak.
    private val pendingStore = ChunkedBuffer()

    /**
     * Logical bytes the cutter retains right now: the active segment, the
     * pending PES and the copied program tables.
     */
    internal fun bufferedBytes(): Long =
        segment.size + pendingStore.size + (patPacket?.size ?: 0) + (pmtPacket?.size ?: 0)

    /**
     * Backing capacity for the active data. The pending store's idle reuse
     * chunk is fixed scratch, not growth from the current stream, so it is
     * counted only while a PES is pending.
     */
    internal fun retainedCapacityBytes(): Long =
        segment.capacityBytes() + (if (pending != null) pendingStore.capacityBytes() else 0L) +
            (patPacket?.size ?: 0) + (pmtPacket?.size ?: 0)

    internal fun segmentBytes(): Long = segment.size

    internal fun pendingBytes(): Long = pendingStore.size

    /**
     * True steady-state retention: the media buffers plus the fixed scratch
     * every instance keeps, with chunk rounding included. It stays below
     * maxBufferedBytes + 1 MiB; see the constructor parameter.
     */
    internal fun totalRetainedCapacityBytes(): Long =
        segment.capacityBytes() + pendingStore.capacityBytes() +
            fallbackBuffer.size + PROBE_RESERVED_BYTES + packet.size +
            (patPacket?.size ?: 0) + (pmtPacket?.size ?: 0) +
            (patCc.size + pmtCc.size) * Int.SIZE_BYTES

    /** Checked before retaining [extra] bytes, never after growing a buffer. */
    private fun requireRoom(extra: Long) {
        val retained = segment.size + pendingStore.size +
            (patPacket?.size ?: 0) + (pmtPacket?.size ?: 0)
        if (retained + extra > maxBufferedBytes) throw SegmentBudgetExceeded(maxBufferedBytes)
    }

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
                        processAssembledPacket(onSegment)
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
                if (segmentStarted && segment.size > 0) {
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
                    processAssembledPacket(onSegment)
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

    /**
     * A throw while dispatching a packet must not leave the assembly buffer
     * full: the next feed would otherwise reprocess the same stale packet.
     */
    private fun processAssembledPacket(onSegment: (CutSegment) -> Unit) {
        try {
            processingPacket(packet, onSegment)
        } finally {
            packetFill = 0
        }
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
                // Check before moving the old pending PES into the segment: an
                // overflow must leave the cutter untouched.
                requireRoom(TS_PACKET_BYTES.toLong())
                flushPendingAsNonKeyframe()
                val scanner = NalScanner(videoCodec)
                val next = PendingPes(scanner)
                pendingStore.write(packet, 0, TS_PACKET_BYTES)
                val esStart = parsePes(packet, payloadStart, next)
                scanNal(next, packet, esStart)
                pending = next
                if (next.resolved) resolvePending(next, onSegment)
            } else {
                val current = pending
                if (current != null) {
                    requireRoom(TS_PACKET_BYTES.toLong())
                    pendingStore.write(packet, 0, TS_PACKET_BYTES)
                    if (!current.resolved) {
                        scanNal(current, packet, payloadStart)
                        if (current.resolved) resolvePending(current, onSegment)
                    }
                } else if (segmentStarted) {
                    writeSegment(packet)
                }
            }
        } else {
            val current = pending
            if (current != null) {
                requireRoom(TS_PACKET_BYTES.toLong())
                pendingStore.write(packet, 0, TS_PACKET_BYTES)
            } else if (segmentStarted) {
                writeSegment(packet)
            }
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
        val pendingBytes = pendingStore.size
        val pts = resolved.pts
        if (resolved.keyframe) {
            val hasActive = segmentStarted && segment.size > 0
            if (hasActive) {
                val delta = deltaSeconds(segmentStartPts, pts)
                val largeEnough = delta != null && delta >= targetSeconds - DURATION_EPSILON
                val discontinuity = delta == null
                // A keyframe cut here is normal for a long enough PTS delta or a
                // discontinuity. The byte-size term is only an absolute backstop
                // for a caller that raises maxBufferedBytes above
                // MAX_SEGMENT_BYTES: with the default budget the ingress check
                // throws before the segment reaches it.
                if (largeEnough || discontinuity || segment.size >= MAX_SEGMENT_BYTES) {
                    // The new segment must fit before the old one is emitted:
                    // an overflow is non-mutating and publishes nothing.
                    requireStartRoom(pendingBytes)
                    if (pending === resolved) pending = null
                    val bytes = segment.toByteArray()
                    val seconds = if (delta != null && delta > MIN_DURATION_SECONDS) delta else estimateSeconds(bytes.size)
                    onSegment(CutSegment(bytes, seconds))
                    startNewSegment()
                    appendPending()
                    segmentStartPts = pts
                } else {
                    if (pending === resolved) pending = null
                    appendPending()
                }
            } else {
                requireStartRoom(pendingBytes)
                if (pending === resolved) pending = null
                resetSegment()
                startNewSegment()
                appendPending()
                segmentStartPts = pts
            }
            lastVideoPts = pts
        } else {
            if (pending === resolved) pending = null
            if (segmentStarted) appendPending()
            pts?.let { lastVideoPts = it }
        }
        pendingStore.resetReusable()
    }

    private fun flushPendingAsNonKeyframe() {
        val current = pending ?: return
        pending = null
        if (segmentStarted) appendPending()
        current.pts?.let { lastVideoPts = it }
        pendingStore.resetReusable()
    }

    private fun appendPending() {
        pendingStore.writeTo(segment)
    }

    private fun writeSegment(packet: ByteArray) {
        requireRoom(TS_PACKET_BYTES.toLong())
        segment.write(packet)
    }

    /**
     * Room for a new segment's PAT/PMT prefix plus the pending PES it will
     * move. Checked before the old segment is emitted or any state changes,
     * so an overflow publishes nothing.
     */
    private fun requireStartRoom(appendBytes: Long) {
        val pat = patPacket ?: return
        val pmt = pmtPacket ?: return
        if (videoPid <= 0) return
        // The tables are retained once and written again as the prefix.
        if ((pat.size + pmt.size) * 2L + appendBytes > maxBufferedBytes) {
            throw SegmentBudgetExceeded(maxBufferedBytes)
        }
    }

    private fun startNewSegment() {
        val pat = patPacket
        val pmt = pmtPacket
        resetSegment()
        segmentStarted = true
        if (pat != null && pmt != null && videoPid > 0) {
            segment.write(withContinuity(pat, patCc))
            segment.write(withContinuity(pmt, pmtCc))
        }
    }

    private fun resetSegment() {
        segment.resetReusable()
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
            requireRoom(if (patPacket == null) TS_PACKET_BYTES.toLong() else 0L)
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
            requireRoom(if (pmtPacket == null) TS_PACKET_BYTES.toLong() else 0L)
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

    /**
     * Append-only byte store in fixed chunks.
     *
     * Unlike [ByteArrayOutputStream] it never pins a power-of-two buffer (up to
     * twice the logical size), and unlike a packet list it does not allocate
     * one object per 188-byte TS packet. [reset] drops every chunk, so a cut
     * returns the memory instead of keeping the largest segment forever.
     */
    private class ChunkedBuffer(private val chunkBytes: Int = 64 * 1024) {
        private val chunks = ArrayList<ByteArray>()
        private var lastChunkUsed = 0

        var size: Long = 0L
            private set

        fun write(source: ByteArray, offset: Int = 0, length: Int = source.size) {
            var read = offset
            var remaining = length
            while (remaining > 0) {
                if (chunks.isEmpty() || lastChunkUsed == chunkBytes) {
                    chunks.add(ByteArray(chunkBytes))
                    lastChunkUsed = 0
                }
                val chunk = chunks[chunks.size - 1]
                val take = minOf(remaining, chunkBytes - lastChunkUsed)
                System.arraycopy(source, read, chunk, lastChunkUsed, take)
                lastChunkUsed += take
                read += take
                remaining -= take
                size += take
            }
        }

        fun writeTo(destination: ChunkedBuffer) {
            for (index in chunks.indices) {
                val length = if (index == chunks.size - 1) lastChunkUsed else chunkBytes
                destination.write(chunks[index], 0, length)
            }
        }

        fun toByteArray(): ByteArray {
            val out = ByteArray(size.toInt())
            var written = 0
            for (index in chunks.indices) {
                val length = minOf(chunkBytes, out.size - written)
                System.arraycopy(chunks[index], 0, out, written, length)
                written += length
            }
            return out
        }

        fun capacityBytes(): Long = chunks.size.toLong() * chunkBytes

        /**
         * Clears the content but keeps at most one chunk for the next use.
         * A cut or a resolved PES then costs no allocation, while a large PES
         * still drops every extra chunk instead of pinning its peak.
         */
        fun resetReusable() {
            while (chunks.size > 1) chunks.removeAt(chunks.size - 1)
            lastChunkUsed = 0
            size = 0
        }
    }

    companion object {
        const val TS_PACKET_BYTES = 188
        private const val TS_SYNC_BYTE: Byte = 0x47
        private const val PAT_PID = 0
        private const val STREAM_TYPE_H264 = 0x1B
        private const val STREAM_TYPE_HEVC = 0x24
        private const val TS_PROBE_BYTES = TS_PACKET_BYTES * 2
        // ByteArrayOutputStream doubles: holding 376 B reserves at most 752 B.
        private const val PROBE_RESERVED_BYTES = TS_PROBE_BYTES * 2

        const val DEFAULT_TARGET_SECONDS = 2.0
        const val DEFAULT_FALLBACK_BYTES = 512 * 1024

        private const val MAX_SEGMENT_BYTES = 32 * 1024 * 1024
        private const val PTS_HZ = 90_000.0
        private const val PTS_MASK = 0x1FFFFFFFFL
        private const val MAX_DURATION_SECONDS = 60.0
        private const val MIN_DURATION_SECONDS = 0.04
        private const val DURATION_EPSILON = 0.000_001
        private const val FALLBACK_BYTES_PER_SECOND = 500_000.0
    }
}
