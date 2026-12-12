package com.iptvplayer.core.player.timeshift

import com.iptvplayer.core.common.bestEffort
import com.iptvplayer.core.data.prefs.TimeshiftStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * A local live proxy with a sliding window.
 *
 * One upstream connection, served to the player as a normal live HLS playlist on
 * loopback. Because the playlist is *ours*, the window is seekable: the scrub bar
 * and "Go live" work on a stream the provider never let us move in. It is also
 * the only design that fits a panel which refuses a second concurrent stream,
 * since the player never opens the upstream itself.
 *
 * The cost is the ring: the bytes are kept (disk or RAM) up to the chosen budget.
 */
class TimeshiftProxy(
    private val client: OkHttpClient,
    private val storage: TimeshiftStorage,
    private val budgetBytes: Long,
    private val directory: File,
    segmentBytes: Long = DEFAULT_SEGMENT_BYTES,
) {
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var call: okhttp3.Call? = null
    private val sequence = AtomicLong(0)
    // A cut on a packet boundary: see alignedSegmentBytes.
    private val segmentSize: Long = alignedSegmentBytes(segmentBytes)
    private val ring = TimeshiftRing(budgetBytes, segmentSeconds = segmentSize / 512_000.0)
    private val store: SegmentStore =
        if (storage == TimeshiftStorage.Ram) MemorySegmentStore() else DiskSegmentStore(directory)
    private var server: TimeshiftServer? = null
    private val written = HashSet<String>()
    /** Shared with the server: written by the copy loop, read by the requests. */
    private val window = LiveWindowMachine()
    private var publishedSeconds = 0.0
    private var startedAt = 0L
    private var totalBytes = 0L
    private var onEdge: ((Double) -> Unit)? = null

    /**
     * Opens [url] once and returns the loopback playlist the player should read.
     * The call returns immediately: the server answers the playlist when the
     * first segment exists, and redirects to [url] if the upstream refuses.
     */
    fun start(url: String, onEdge: ((Double) -> Unit)? = null): String {
        stop()
        // A cancelled scope cannot be reused: each stream gets a fresh one.
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        this.onEdge = onEdge
        publishedSeconds = 0.0
        startedAt = System.currentTimeMillis()
        totalBytes = 0L
        sequence.set(0)
        written.clear()
        store.clear()
        if (storage == TimeshiftStorage.Ram) {
            // Growing on disk one session and in memory the next would leave the
            // old files behind for good.
            bestEffort { directory.deleteRecursively() }
        }
        val local = TimeshiftServer(ring, store, url, window = window)
        server = local
        local.start()

        job = scope.launch {
            try {
                val active = client.newCall(Request.Builder().url(url).get().build())
                call = active
                active.execute().use { response ->
                    val body = response.body
                    if (!response.isSuccessful) {
                        window.onUpstreamFailed()
                        return@use
                    }
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        val cutter = SegmentCutter(segmentSize.toInt())
                        while (isActive) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            cutter.feed(buffer, read) { publish(it) }
                        }
                        // The tail the old loop dropped: the viewer already
                        // received those bytes.
                        cutter.flush { publish(it) }
                    }
                    // The provider closed the stream. Without this the server
                    // keeps serving a window that no longer grows and the player
                    // buffers against a dead live edge forever.
                    window.onUpstreamClosed()
                }
            } catch (_: Exception) {
                // The player is already reading the loopback playlist; if it never
                // produces a segment the server redirects it to the real stream.
                window.onUpstreamFailed()
            }
        }
        return local.playlistUrl()
    }

    fun stop() {
        call?.cancel()
        call = null
        job?.cancel()
        job = null
        scope.cancel()
        server?.stop()
        server = null
        store.clear()
        written.clear()
        window.onStopped()
        onEdge = null
    }

    private fun publish(chunk: ByteArray) {
        val index = sequence.incrementAndGet() - 1
        val name = "seg_$index.ts"
        store.put(name, chunk)
        written += name
        // The duration of a chunk comes from the stream's average throughput,
        // not from when this chunk landed: the reader delivers several at once
        // after a stall, and per-chunk timing would call those half-second
        // chunks. Timestamps inside the transport stream would be exact; this
        // is the honest estimate this side can make without parsing it.
        totalBytes += chunk.size
        val elapsedSeconds = (System.currentTimeMillis() - startedAt) / 1000.0
        val averageBps = if (elapsedSeconds > 2.0) totalBytes * 8.0 / elapsedSeconds else 0.0
        val seconds = if (averageBps > 1_000) {
            (chunk.size * 8.0 / averageBps).coerceIn(0.4, 10.0)
        } else {
            chunk.size / 512_000.0
        }
        window.onSegmentPublished()
        ring.add(
            TimeshiftSegment(
                sequence = index,
                name = name,
                bytes = chunk.size.toLong(),
                seconds = seconds,
            ),
        )
        publishedSeconds += seconds
        onEdge?.invoke(publishedSeconds)
        // Whatever fell out of the window is dead weight in the store too, but
        // not instantly: a player that loaded the playlist a second ago may still
        // ask for a segment that just left the window, and a 404 there is a fatal
        // load error instead of a skipped frame. One reload of grace.
        val alive = ring.all().mapTo(HashSet()) { it.name }
        val stale = written.filterNot { it in alive }
        if (stale.isNotEmpty()) {
            written.removeAll(stale.toSet())
            scope.launch {
                kotlinx.coroutines.delay(EVICTED_SEGMENT_GRACE_MS)
                stale.forEach { store.remove(it) }
            }
        }
    }

    companion object {
        /** A transport-stream packet. Cuts that ignore it start mid-header. */
        const val TS_PACKET_BYTES = 188L

        /** How long an evicted segment is kept, so a racing request is not a 404. */
        const val EVICTED_SEGMENT_GRACE_MS = 10_000L

        /**
         * About one second of a 4 Mbps channel.
         *
         * The proxy is behind the broadcast by one segment plus the playlist
         * refresh, so a smaller segment is a smaller delay. Below this, the
         * playlist churn stops being worth it.
         */
        const val DEFAULT_SEGMENT_BYTES = 524_288L
    }
}

/**
 * Rounds a segment size down to a whole number of transport-stream packets.
 *
 * 524,288 is not a multiple of 188: every segment began and ended mid-packet,
 * and nothing guaranteed a PAT/PMT at offset 0 for the player to resynchronise
 * on. A packet boundary costs a few hundred bytes and makes each segment a
 * valid stream on its own.
 */
internal fun alignedSegmentBytes(requested: Long): Long {
    val packets = (requested / TimeshiftProxy.TS_PACKET_BYTES).coerceAtLeast(1L)
    return packets * TimeshiftProxy.TS_PACKET_BYTES
}
