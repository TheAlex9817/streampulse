package com.iptvplayer.core.player.timeshift

import com.iptvplayer.core.data.prefs.TimeshiftStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * Client-side timeshift: tee the live stream into a ring while it plays.
 *
 * A live MPEG-TS stream has no DVR window, so the player refuses to move in it.
 * This recorder turns it into one: it copies the bytes it receives into fixed
 * chunks, publishes them as a local HLS window (a playlist without an end list)
 * and lets the player read *that* instead, where seeking is a normal file read.
 *
 * It costs a second connection to the provider and the memory or disk of the
 * chosen budget, which is why it is off unless the viewer asks for it.
 */
class TimeshiftRecorder(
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
    private var ring = TimeshiftRing(budgetBytes, segmentSeconds = 2.0)
    private var ramServer: TimeshiftServer? = null
    private var handedOver = false

    /**
     * Starts copying [url]. [onReady] fires once with the local playlist URI the
     * player can open; it fires at most once per [start].
     */
    fun start(url: String, onReady: (String) -> Unit) {
        stop()
        handedOver = false
        sequence.set(0)
        ring = TimeshiftRing(budgetBytes, segmentSeconds = 2.0)
        val server = if (storage == TimeshiftStorage.Ram) TimeshiftServer(ring).also { it.start() } else null
        ramServer = server
        directory.deleteRecursively()
        directory.mkdirs()

        job = scope.launch {
            try {
                val request = Request.Builder().url(url).get().build()
                val active = client.newCall(request)
                call = active
                active.execute().use { response ->
                    val body = response.body
                    if (!response.isSuccessful || body == null) return@use
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        val pending = java.io.ByteArrayOutputStream()
                        while (isActive) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            pending.write(buffer, 0, read)
                            while (pending.size() >= segmentBytes) {
                                val chunk = pending.toByteArray().copyOfRange(0, segmentBytes.toInt())
                                val rest = pending.toByteArray().copyOfRange(segmentBytes.toInt(), pending.size())
                                pending.reset()
                                pending.write(rest)
                                publish(chunk, server)
                                if (ring.ready && !handedOver) {
                                    handedOver = true
                                    onReady(server?.playlistUrl() ?: playlistFile().toURI().toString())
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // A ring that cannot read the stream simply never becomes ready:
                // playback keeps using the live source.
            }
        }
    }

    fun stop() {
        call?.cancel()
        call = null
        job?.cancel()
        job = null
        ramServer?.stop()
        ramServer = null
        directory.deleteRecursively()
    }

    private fun publish(chunk: ByteArray, server: TimeshiftServer?) {
        val index = sequence.incrementAndGet() - 1
        val name = "seg_$index.ts"
        if (server != null) {
            server.put(name, chunk)
        } else {
            File(directory, name).writeBytes(chunk)
        }
        ring.add(
            TimeshiftSegment(
                sequence = index,
                name = name,
                bytes = chunk.size.toLong(),
                // Approximate: the player trusts the timestamps inside the TS.
                seconds = segmentBytes / 512_000.0,
            ),
        )
        // Whatever the ring evicted is dead weight on disk too.
        if (server == null) {
            val alive = ring.all().mapTo(HashSet()) { it.name }
            directory.listFiles()?.forEach { file ->
                if (file.name.startsWith("seg_") && file.name !in alive) file.delete()
            }
            playlistFile().writeText(ring.playlist())
        }
    }

    private fun playlistFile(): File = File(directory, "index.m3u8")

    companion object {
        /** About two seconds of a 4 Mbps channel. */
        const val DEFAULT_SEGMENT_BYTES = 1_048_576L
    }
}
