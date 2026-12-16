package com.iptvplayer

import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import kotlin.concurrent.thread

/**
 * Minimal HTTP upstream that serves one MPEG-TS file to the proxy or player.
 *
 * By default it binds loopback and closes after one body, which is what the
 * timeshift fixture tests want. Passing a LAN [host] lets the cast-source test
 * use a genuinely non-loopback upstream; [continuous] keeps the connection open
 * and replays the body so a live player does not reach the end of the fixture
 * while a background/remote test is still exercising it.
 *
 * In continuous mode the replay is a valid live stream: each loop advances
 * PES PTS/DTS and PCR timestamps by the parsed cycle duration, carries every
 * PID's continuity counter across the loop boundary, and is paced at realtime
 * after a small initial prebuffer so the media timeline advances normally.
 */
class LocalTsServer(
    private val body: ByteArray,
    private val host: String = "127.0.0.1",
    private val continuous: Boolean = false,
) {

    private val socket = ServerSocket(0, 16, InetAddress.getByName(host))
    private val clients: MutableSet<Socket> = Collections.synchronizedSet(HashSet())
    private val continuousPlan: ContinuousTsPlan? =
        if (continuous) runCatching { ContinuousTsPlan.parse(body) }.getOrNull() else null

    val port: Int get() = socket.localPort

    fun url(path: String = "/live.ts"): String = "http://$host:$port$path"

    @Volatile
    private var running = true

    fun start() {
        thread(isDaemon = true, name = "local-ts-accept") {
            while (running && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                clients.add(client)
                thread(isDaemon = true, name = "local-ts-serve") { serve(client) }
            }
        }
    }

    fun stop() {
        running = false
        runCatching { socket.close() }
        val open = synchronized(clients) { clients.toList() }
        open.forEach { runCatching { it.close() } }
        clients.clear()
    }

    private fun serve(client: Socket) {
        runCatching {
            client.use { connection ->
                val input = connection.getInputStream().bufferedReader()
                val requestLine = input.readLine().orEmpty()
                while (true) {
                    val line = input.readLine() ?: break
                    if (line.isEmpty()) break
                }
                if (!requestLine.startsWith("GET ")) {
                    connection.getOutputStream().write(
                        "HTTP/1.1 405 Method Not Allowed\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .toByteArray(),
                    )
                    return
                }
                val out = connection.getOutputStream()
                if (continuous) {
                    out.write(
                        ("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\n" +
                            "Connection: close\r\n\r\n").toByteArray(),
                    )
                    out.flush()
                    val plan = continuousPlan
                    if (plan != null) {
                        serveContinuous(connection, out, plan)
                    } else {
                        while (running && !connection.isClosed) {
                            out.write(body)
                            out.flush()
                            // Backpressure and a small pause keep the replay from
                            // spinning a CPU as fast as the socket accepts bytes.
                            runCatching { Thread.sleep(20) }
                        }
                    }
                } else {
                    out.write(
                        ("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\n" +
                            "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray(),
                    )
                    out.write(body)
                    out.flush()
                }
            }
        }
        clients.remove(client)
    }

    private fun serveContinuous(connection: Socket, out: OutputStream, plan: ContinuousTsPlan) {
        val cycle = ByteArray(plan.packetCount * TS_PACKET_SIZE)
        val nextCounters = HashMap<Int, Int>()
        val startNanos = System.nanoTime()
        // Deliver a short initial cushion immediately so first-frame startup is
        // not delayed by pacing; afterwards output stays this far ahead of wall
        // time at exactly realtime media rate.
        val prebufferNanos = ticksToNanos(minOf(plan.cycleTicks, PREBUFFER_TICKS))
        var cycleIndex = 0L
        while (running && !connection.isClosed) {
            body.copyInto(cycle)
            val offsetTicks = (cycleIndex * plan.cycleTicks) and TIMESTAMP_MASK
            if (offsetTicks != 0L) plan.applyTimestampOffset(cycle, offsetTicks)
            plan.applyContinuityCounters(cycle, nextCounters)
            val cycleMediaTicks = cycleIndex * plan.cycleTicks
            for (packet in 0 until plan.packetCount) {
                val mediaTicks = cycleMediaTicks + plan.packetTimeTicks[packet]
                val targetNanos = startNanos + ticksToNanos(mediaTicks) - prebufferNanos
                if (!awaitUntil(targetNanos, connection)) return
                out.write(cycle, packet * TS_PACKET_SIZE, TS_PACKET_SIZE)
            }
            out.flush()
            cycleIndex++
        }
    }

    private fun awaitUntil(targetNanos: Long, connection: Socket): Boolean {
        while (running && !connection.isClosed) {
            val remaining = targetNanos - System.nanoTime()
            if (remaining <= 0L) return true
            val sleepMs = minOf(100L, maxOf(1L, remaining / 1_000_000L))
            try {
                Thread.sleep(sleepMs)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        return false
    }
}

private const val TS_PACKET_SIZE = 188
private const val TICKS_PER_SECOND = 90_000L
private const val TIMESTAMP_MASK = (1L shl 33) - 1L
private const val PREBUFFER_TICKS = 2L * TICKS_PER_SECOND

private data class TimestampField(val offset: Int, val value: Long)
private data class PcrField(val offset: Int, val base: Long)

private class ContinuousTsPlan(
    val packetCount: Int,
    val packetTimeTicks: LongArray,
    val cycleTicks: Long,
    private val pids: IntArray,
    private val hasPayload: BooleanArray,
    private val timestampFields: List<TimestampField>,
    private val pcrFields: List<PcrField>,
) {

    fun applyTimestampOffset(buffer: ByteArray, offsetTicks: Long) {
        timestampFields.forEach { field ->
            writeTimestamp(buffer, field.offset, (field.value + offsetTicks) and TIMESTAMP_MASK)
        }
        pcrFields.forEach { field ->
            writePcrBase(buffer, field.offset, (field.base + offsetTicks) and TIMESTAMP_MASK)
        }
    }

    fun applyContinuityCounters(buffer: ByteArray, next: MutableMap<Int, Int>) {
        for (index in 0 until packetCount) {
            if (!hasPayload[index]) continue
            val pid = pids[index]
            if (pid == 0x1FFF) continue
            val counter = ((next[pid] ?: -1) + 1) and 0x0F
            val at = index * TS_PACKET_SIZE + 3
            buffer[at] = ((buffer[at].toInt() and 0xF0) or counter).toByte()
            next[pid] = counter
        }
    }

    companion object {
        fun parse(body: ByteArray): ContinuousTsPlan? {
            if (body.isEmpty() || body.size % TS_PACKET_SIZE != 0) return null
            val packetCount = body.size / TS_PACKET_SIZE
            val pids = IntArray(packetCount)
            val hasPayload = BooleanArray(packetCount)
            val timestampFields = ArrayList<TimestampField>()
            val pcrFields = ArrayList<PcrField>()
            val pesTimeline = arrayOfNulls<Long>(packetCount)
            val pcrTimeline = arrayOfNulls<Long>(packetCount)
            val presentationValues = ArrayList<Long>()
            val pcrValues = ArrayList<Long>()

            for (index in 0 until packetCount) {
                val start = index * TS_PACKET_SIZE
                if ((body[start].toInt() and 0xFF) != 0x47) return null
                val byte1 = body[start + 1].toInt() and 0xFF
                val pid = ((byte1 and 0x1F) shl 8) or (body[start + 2].toInt() and 0xFF)
                pids[index] = pid
                val afc = (body[start + 3].toInt() ushr 4) and 0x03
                var payloadOffset = 4
                if (afc == 2 || afc == 3) {
                    val adaptationLength = body[start + 4].toInt() and 0xFF
                    if (adaptationLength >= 7 && (body[start + 5].toInt() and 0x10) != 0) {
                        val offset = start + 6
                        val base = readPcrBase(body, offset)
                        pcrFields.add(PcrField(offset, base))
                        pcrTimeline[index] = base
                        pcrValues.add(base)
                    }
                    payloadOffset = 5 + adaptationLength
                }
                val payload = when (afc) {
                    1 -> true
                    3 -> payloadOffset < TS_PACKET_SIZE
                    else -> false
                }
                hasPayload[index] = payload
                val pusi = (byte1 and 0x40) != 0
                if (pusi && payload && payloadOffset + 9 <= TS_PACKET_SIZE &&
                    body[start + payloadOffset].toInt() == 0 &&
                    body[start + payloadOffset + 1].toInt() == 0 &&
                    body[start + payloadOffset + 2].toInt() == 1
                ) {
                    val flags = body[start + payloadOffset + 7].toInt() and 0xFF
                    val ptsOffset = start + payloadOffset + 9
                    val dtsOffset = start + payloadOffset + 14
                    val hasPts = (flags and 0x80) != 0 && payloadOffset + 14 <= TS_PACKET_SIZE
                    val hasDts = (flags and 0x40) != 0 && payloadOffset + 19 <= TS_PACKET_SIZE
                    val pts = if (hasPts) readTimestamp(body, ptsOffset) else null
                    val dts = if (hasDts) readTimestamp(body, dtsOffset) else null
                    if (pts != null) {
                        timestampFields.add(TimestampField(ptsOffset, pts))
                        presentationValues.add(pts)
                    }
                    if (dts != null) {
                        timestampFields.add(TimestampField(dtsOffset, dts))
                        if (pts == null) presentationValues.add(dts)
                    }
                    pesTimeline[index] = dts ?: pts
                }
            }

            val durationValues = if (presentationValues.isNotEmpty()) presentationValues else pcrValues
            val cycleTicks = cycleDurationTicks(durationValues) ?: return null
            val timeline = if (pesTimeline.any { it != null }) pesTimeline else pcrTimeline
            var origin: Long? = null
            for (value in timeline) {
                if (value != null) {
                    origin = value
                    break
                }
            }
            val base = origin ?: return null
            val packetTimeTicks = LongArray(packetCount)
            var current = base
            for (index in 0 until packetCount) {
                val timestamp = timeline[index]
                if (timestamp != null) current = maxOf(current, timestamp)
                packetTimeTicks[index] = maxOf(0L, current - base)
            }
            return ContinuousTsPlan(
                packetCount = packetCount,
                packetTimeTicks = packetTimeTicks,
                cycleTicks = cycleTicks,
                pids = pids,
                hasPayload = hasPayload,
                timestampFields = timestampFields,
                pcrFields = pcrFields,
            )
        }

        private fun cycleDurationTicks(values: List<Long>): Long? {
            if (values.size < 2) return null
            val sorted = values.distinct().sorted()
            if (sorted.size < 2) return null
            val deltas = ArrayList<Long>(sorted.size - 1)
            for (index in 1 until sorted.size) {
                val delta = sorted[index] - sorted[index - 1]
                if (delta > 0L) deltas.add(delta)
            }
            if (deltas.isEmpty()) return null
            deltas.sort()
            val step = deltas[deltas.size / 2]
            val duration = sorted.last() - sorted.first() + step
            return duration.takeIf { it > 0L }
        }
    }
}

private fun ticksToNanos(ticks: Long): Long {
    val seconds = ticks / TICKS_PER_SECOND
    val remainder = ticks % TICKS_PER_SECOND
    return seconds * 1_000_000_000L + remainder * 1_000_000_000L / TICKS_PER_SECOND
}

private fun readTimestamp(buffer: ByteArray, offset: Int): Long {
    val b0 = buffer[offset].toInt() and 0xFF
    val b1 = buffer[offset + 1].toInt() and 0xFF
    val b2 = buffer[offset + 2].toInt() and 0xFF
    val b3 = buffer[offset + 3].toInt() and 0xFF
    val b4 = buffer[offset + 4].toInt() and 0xFF
    return (((b0 ushr 1) and 0x07).toLong() shl 30) or
        (b1.toLong() shl 22) or
        (((b2 ushr 1) and 0x7F).toLong() shl 15) or
        (b3.toLong() shl 7) or
        ((b4 ushr 1) and 0x7F).toLong()
}

private fun writeTimestamp(buffer: ByteArray, offset: Int, ticks: Long) {
    val value = ticks and TIMESTAMP_MASK
    val prefix = buffer[offset].toInt() and 0xF0
    buffer[offset] = (prefix or (((value ushr 30) and 0x07).toInt() shl 1) or 1).toByte()
    buffer[offset + 1] = ((value ushr 22) and 0xFF).toByte()
    buffer[offset + 2] = ((((value ushr 15) and 0x7F).toInt() shl 1) or 1).toByte()
    buffer[offset + 3] = ((value ushr 7) and 0xFF).toByte()
    buffer[offset + 4] = ((((value and 0x7F).toInt() shl 1) or 1)).toByte()
}

private fun readPcrBase(buffer: ByteArray, offset: Int): Long {
    val b0 = buffer[offset].toInt() and 0xFF
    val b1 = buffer[offset + 1].toInt() and 0xFF
    val b2 = buffer[offset + 2].toInt() and 0xFF
    val b3 = buffer[offset + 3].toInt() and 0xFF
    val b4 = buffer[offset + 4].toInt() and 0xFF
    return (b0.toLong() shl 25) or
        (b1.toLong() shl 17) or
        (b2.toLong() shl 9) or
        (b3.toLong() shl 1) or
        ((b4.toLong() ushr 7) and 1L)
}

private fun writePcrBase(buffer: ByteArray, offset: Int, base: Long) {
    val value = base and TIMESTAMP_MASK
    buffer[offset] = ((value ushr 25) and 0xFF).toByte()
    buffer[offset + 1] = ((value ushr 17) and 0xFF).toByte()
    buffer[offset + 2] = ((value ushr 9) and 0xFF).toByte()
    buffer[offset + 3] = ((value ushr 1) and 0xFF).toByte()
    val extensionAndReserved = buffer[offset + 4].toLong() and 0x7F
    buffer[offset + 4] = ((((value and 1L) shl 7) or extensionAndReserved)).toByte()
}
