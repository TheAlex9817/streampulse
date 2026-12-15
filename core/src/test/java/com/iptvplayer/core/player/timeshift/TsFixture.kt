package com.iptvplayer.core.player.timeshift

/** Small, hand-built MPEG-TS streams for cutter and session tests. */
internal object TsFixture {

    enum class Codec(val streamType: Int) { H264(0x1B), HEVC(0x24) }

    data class Frame(
        val pts: Long,
        val keyframe: Boolean,
        /** Split the PES header and the IDR slice across two TS packets. */
        val splitNal: Boolean = false,
    )

    const val PMT_PID = 0x1000
    const val VIDEO_PID = 0x0100
    private const val VIDEO_STREAM_ID = 0xE0

    fun stream(
        frames: List<Frame>,
        codec: Codec = Codec.H264,
        patEvery: Int = 0,
    ): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var patCc = 0
        var pmtCc = 0
        var videoCc = 0
        out.write(patPacket(patCc++))
        out.write(pmtPacket(codec.streamType, pmtCc++))
        frames.forEachIndexed { index, frame ->
            if (patEvery > 0 && index > 0 && index % patEvery == 0) {
                out.write(patPacket(patCc++))
                out.write(pmtPacket(codec.streamType, pmtCc++))
            }
            val packets = pesPackets(frame, codec, videoCc)
            videoCc = (videoCc + packets.size) and 0x0F
            packets.forEach { out.write(it) }
        }
        return out.toByteArray()
    }

    fun patPacket(cc: Int, pmtPid: Int = PMT_PID): ByteArray {
        // One program, section_length = 13 (from transport_stream_id to CRC).
        val section = byteArrayOf(
            0x00,
            0xB0.toByte(), 0x0D,
            0x00, 0x01,
            0xC1.toByte(), 0x00, 0x00,
            0x00, 0x01,
            (0xE0 or ((pmtPid shr 8) and 0x1F)).toByte(), (pmtPid and 0xFF).toByte(),
            0, 0, 0, 0,
        )
        return packet(0, pusi = true, payload = byteArrayOf(0x00) + section, cc = cc)
    }

    fun pmtPacket(streamType: Int, cc: Int, videoPid: Int = VIDEO_PID, pmtPid: Int = PMT_PID): ByteArray {
        val sectionLength = 13 + 5
        val section = ByteArray(sectionLength + 3 - 4 + 4)
        section[0] = 0x02
        section[1] = (0xB0 or ((sectionLength shr 8) and 0x0F)).toByte()
        section[2] = (sectionLength and 0xFF).toByte()
        section[3] = 0x00
        section[4] = 0x01
        section[5] = 0xC1.toByte()
        section[6] = 0x00
        section[7] = 0x00
        section[8] = (0xE0 or ((videoPid shr 8) and 0x1F)).toByte()
        section[9] = (videoPid and 0xFF).toByte()
        section[10] = 0xF0.toByte()
        section[11] = 0x00
        section[12] = streamType.toByte()
        section[13] = (0xE0 or ((videoPid shr 8) and 0x1F)).toByte()
        section[14] = (videoPid and 0xFF).toByte()
        section[15] = 0xF0.toByte()
        section[16] = 0x00
        // Last four bytes stay zero as the CRC placeholder.
        return packet(pmtPid, pusi = true, payload = byteArrayOf(0x00) + section, cc = cc)
    }

    fun pesPackets(frame: Frame, codec: Codec, startCc: Int, videoPid: Int = VIDEO_PID): List<ByteArray> {
        val accessUnit = java.io.ByteArrayOutputStream()
        // AUD then slice NAL; an optional SPS/PPS padding nibble makes the NAL
        // land in the second TS packet for splitNal frames.
        if (codec == Codec.H264) {
            accessUnit.write(byteArrayOf(0, 0, 0, 1, 0x09, 0xF0.toByte()))
        } else {
            accessUnit.write(byteArrayOf(0, 0, 0, 1, 0x46, 0x01))
        }
        if (frame.splitNal) {
            accessUnit.write(ByteArray(170) { 0x55 })
        }
        accessUnit.write(byteArrayOf(0, 0, 0, 1))
        if (codec == Codec.H264) {
            accessUnit.write(if (frame.keyframe) 0x65 else 0x41)
        } else {
            val type = if (frame.keyframe) 19 else 1
            accessUnit.write((type shl 1) and 0xFE)
            accessUnit.write(0x01)
        }
        accessUnit.write(ByteArray(16) { it.toByte() })

        val es = accessUnit.toByteArray()
        val pesHeader = ByteArray(14)
        pesHeader[0] = 0
        pesHeader[1] = 0
        pesHeader[2] = 1
        pesHeader[3] = VIDEO_STREAM_ID.toByte()
        pesHeader[4] = 0
        pesHeader[5] = 0
        pesHeader[6] = 0x80.toByte()
        pesHeader[7] = 0x80.toByte()
        pesHeader[8] = 5
        writePts(pesHeader, 9, frame.pts)
        val pes = pesHeader + es

        val packets = ArrayList<ByteArray>()
        var offset = 0
        var cc = startCc
        var first = true
        while (offset < pes.size) {
            val take = minOf(184, pes.size - offset)
            val payload = pes.copyOfRange(offset, offset + take)
            packets.add(packet(videoPid, pusi = first, payload = payload, cc = cc))
            first = false
            offset += take
            cc = (cc + 1) and 0x0F
        }
        return packets
    }

    fun packet(pid: Int, pusi: Boolean, payload: ByteArray, cc: Int): ByteArray {
        require(payload.size <= 184)
        val bytes = ByteArray(188) { 0xFF.toByte() }
        bytes[0] = 0x47
        bytes[1] = (((if (pusi) 0x40 else 0x00) or ((pid shr 8) and 0x1F))).toByte()
        bytes[2] = (pid and 0xFF).toByte()
        bytes[3] = (0x10 or (cc and 0x0F)).toByte()
        System.arraycopy(payload, 0, bytes, 4, payload.size)
        return bytes
    }

    private fun writePts(out: ByteArray, at: Int, pts: Long) {
        val p = pts and 0x1FFFFFFFFL
        out[at] = ((((p shr 30) and 0x07) shl 1) or 0x21).toByte()
        out[at + 1] = ((p shr 22) and 0xFF).toByte()
        out[at + 2] = ((((p shr 15) and 0x7F) shl 1) or 0x01).toByte()
        out[at + 3] = ((p shr 7) and 0xFF).toByte()
        out[at + 4] = (((p and 0x7F) shl 1) or 0x01).toByte()
    }

    fun packetPid(segment: ByteArray, packetIndex: Int): Int {
        val at = packetIndex * 188
        return ((segment[at + 1].toInt() and 0x1F) shl 8) or (segment[at + 2].toInt() and 0xFF)
    }

    fun packetPusi(segment: ByteArray, packetIndex: Int): Boolean =
        (segment[packetIndex * 188 + 1].toInt() and 0x40) != 0

    /** PTS of a video PES packet at [packetIndex], assuming a plain PES header. */
    fun packetPts(segment: ByteArray, packetIndex: Int): Long {
        val at = packetIndex * 188 + 4
        val b0 = segment[at + 9].toInt() and 0xFF
        val b1 = segment[at + 10].toInt() and 0xFF
        val b2 = segment[at + 11].toInt() and 0xFF
        val b3 = segment[at + 12].toInt() and 0xFF
        val b4 = segment[at + 13].toInt() and 0xFF
        return (((b0 shr 1) and 0x07).toLong() shl 30) or
            (b1.toLong() shl 22) or
            (((b2 shr 1) and 0x7F).toLong() shl 15) or
            (b3.toLong() shl 7) or
            ((b4 shr 1) and 0x7F).toLong()
    }
}

internal fun ByteArray.containsBytes(needle: ByteArray): Boolean {
    if (needle.isEmpty()) return true
    outer@ for (start in 0..size - needle.size) {
        for (i in needle.indices) {
            if (this[start + i] != needle[i]) continue@outer
        }
        return true
    }
    return false
}
