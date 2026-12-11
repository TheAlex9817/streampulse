package com.iptvplayer.core.player.timeshift

import com.iptvplayer.core.data.prefs.TimeshiftStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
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
    private val segmentBytes: Long = DEFAULT_SEGMENT_BYTES,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var call: okhttp3.Call? = null
    private val sequence = AtomicLong(0)
    private val ring = TimeshiftRing(budgetBytes, segmentSeconds = segmentBytes / 512_000.0)
    private val store: SegmentStore =
        if (storage == TimeshiftStorage.Ram) MemorySegmentStore() else DiskSegmentStore(directory)
    private var server: TimeshiftServer? = null
    private val written = HashSet<String>()
    private var publishedSeconds = 0.0
    private var onEdge: ((Double) -> Unit)? = null

    /**
     * Opens [url] once and returns the loopback playlist the player should read.
     * The call returns immediately: the server answers the playlist when the
     * first segment exists, and redirects to [url] if the upstream refuses.
     */
    fun start(url: String, onEdge: ((Double) -> Unit)? = null): String {
        stop()
        this.onEdge = onEdge
        publishedSeconds = 0.0
        sequence.set(0)
        written.clear()
        store.clear()
        if (storage == TimeshiftStorage.Ram) {
            // Growing on disk one session and in memory the next would leave the
            // old files behind for good.
            runCatching { directory.deleteRecursively() }
        }
        val local = TimeshiftServer(ring, store, url)
        server = local
        local.start()

        job = scope.launch {
            try {
                val active = client.newCall(Request.Builder().url(url).get().build())
                call = active
                active.execute().use { response ->
                    val body = response.body
                    if (!response.isSuccessful || body == null) {
                        local.upstreamFailed = true
                        return@use
                    }
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        val pending = java.io.ByteArrayOutputStream()
                        while (isActive) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            pending.write(buffer, 0, read)
                            while (pending.size() >= segmentBytes) {
                                val all = pending.toByteArray()
                                val cut = segmentBytes.toInt()
                                publish(all.copyOfRange(0, cut))
                                pending.reset()
                                pending.write(all, cut, all.size - cut)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // The player is already reading the loopback playlist; if it never
                // produces a segment the server redirects it to the real stream.
                local.upstreamFailed = true
            }
        }
        return local.playlistUrl()
    }

    fun stop() {
        call?.cancel()
        call = null
        job?.cancel()
        job = null
        server?.stop()
        server = null
        store.clear()
        written.clear()
        onEdge = null
    }

    private fun publish(chunk: ByteArray) {
        val index = sequence.incrementAndGet() - 1
        val name = "seg_$index.ts"
        store.put(name, chunk)
        written += name
        ring.add(
            TimeshiftSegment(
                sequence = index,
                name = name,
                bytes = chunk.size.toLong(),
                seconds = segmentBytes / 512_000.0,
            ),
        )
        publishedSeconds += segmentBytes / 512_000.0
        onEdge?.invoke(publishedSeconds)
        // Whatever fell out of the window is dead weight in the store too.
        val alive = ring.all().mapTo(HashSet()) { it.name }
        written.filterNot { it in alive }.forEach { stale ->
            store.remove(stale)
            written.remove(stale)
        }
    }

    companion object {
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
