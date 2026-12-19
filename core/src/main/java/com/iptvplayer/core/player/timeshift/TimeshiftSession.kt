package com.iptvplayer.core.player.timeshift

import com.iptvplayer.core.common.bestEffort
import com.iptvplayer.core.data.prefs.TimeshiftStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * One player session's timeshift buffer.
 *
 * Each session gets a unique id and its own cache directory under
 * `cacheDir/timeshift/<sessionId>`, so two concurrent players (for example a
 * floating window over the main player) can start, evict and close without ever
 * deleting each other's segments. [close] stops the loopback server immediately
 * and moves the directory deletion to a background executor; [reapOrphans] at
 * startup removes directories left behind by a killed process.
 *
 * The local server is a source factory rather than a hidden URL: [source]
 * reports the live-window state and both URLs (loopback playlist and original
 * upstream) so the player can fall back to the direct upstream when the proxy
 * failed before its first segment, and Cast can use the real upstream address.
 */
class TimeshiftSession(
    private val client: OkHttpClient,
    private val storage: TimeshiftStorage,
    private val budgetBytes: Long,
    cacheDir: File,
    val id: String = newSessionId(),
    private val targetSeconds: Double = SegmentCutter.DEFAULT_TARGET_SECONDS,
    private val cleanupExecutor: Executor = timeshiftCleanupExecutor,
) {
    /** `cacheDir/timeshift/<sessionId>`: this session owns this directory. */
    val directory: File = SegmentStore.directoryFor(cacheDir, id)

    private val ring = TimeshiftRing(budgetBytes, segmentSeconds = targetSeconds)
    private val store: SegmentStore
    private val written = SegmentLedger()
    private val window = LiveWindowMachine()
    private val sequence = AtomicLong(0)

    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var call: okhttp3.Call? = null
    private var server: TimeshiftServer? = null
    private var upstreamUrl: String = ""
    private var publishedSeconds = 0.0
    private var onEdge: ((Double) -> Unit)? = null
    private var cleanupScheduled = false

    private data class Retired(val name: String, val expiresAt: Long)

    // Evicted names wait one playlist reload in a bounded grace queue instead of
    // one delayed coroutine per published segment. A single pass per publish
    // retires everything whose grace has expired.
    private val retired = ArrayDeque<Retired>()
    private val retiredLock = Any()

    init {
        registerSession(id)
        store = SegmentStore.forSession(cacheDir, id, storage)
    }

    val state: LiveWindow get() = window.state

    val segmentCount: Int get() = ring.size

    /**
     * Seconds still kept in the ring: what a rewind or an instant replay can
     * reach right now. Evicted seconds are gone from here while
     * [publishedSeconds] keeps counting them as the live edge.
     */
    val windowSeconds: Double get() = ring.all().sumOf { it.seconds }

    /**
     * Opens [url] once and returns the loopback playlist the player should read.
     * The call returns immediately: the server answers the playlist when the
     * first segment exists, and redirects to [url] if the upstream refuses.
     *
     * [onState] receives every [LiveWindow] transition, including Failed before
     * the first segment so the player can switch to the direct upstream.
     */
    fun start(
        url: String,
        onEdge: ((Double) -> Unit)? = null,
        onState: ((LiveWindow) -> Unit)? = null,
    ): String {
        require(server == null && !cleanupScheduled) { "A timeshift session starts once" }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        this.onEdge = onEdge
        upstreamUrl = url
        publishedSeconds = 0.0
        sequence.set(0)
        window.listener = onState
        window.onStarted()

        val local = TimeshiftServer(ring, store, url, window = window, sessionId = id)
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
                        val cutter = SegmentCutter(targetSeconds = targetSeconds)
                        while (isActive) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            cutter.feed(buffer, read) { cut -> publish(cut.bytes, cut.seconds) }
                        }
                        // The tail the old loop dropped: the viewer already
                        // received those bytes.
                        cutter.flush { cut -> publish(cut.bytes, cut.seconds) }
                    }
                    // The provider closed the stream. Without this the server
                    // keeps serving a window that no longer grows and the player
                    // buffers against a dead live edge forever.
                    window.onUpstreamClosed()
                }
            } catch (_: Exception) {
                // The player is already reading the loopback playlist; the state
                // tells it to fall back to the direct upstream when this happened
                // before the first segment.
                window.onUpstreamFailed()
            }
        }
        return local.playlistUrl()
    }

    /** The current source description, or null before [start] created a server. */
    fun source(): TimeshiftSource? {
        val local = server ?: return null
        return TimeshiftSource(
            playlistUrl = local.playlistUrl(),
            upstreamUrl = upstreamUrl,
            state = window.state,
            hasSegments = ring.size > 0,
        )
    }

    fun playlistUrl(): String? = server?.playlistUrl()

    /** Stops the upstream and schedules deletion of this session's cache directory. */
    fun close() {
        if (cleanupScheduled) return
        cleanupScheduled = true
        call?.cancel()
        call = null
        job?.cancel()
        job = null
        scope.cancel()
        server?.stop()
        server = null
        window.listener = null
        window.onStopped()
        onEdge = null
        written.clear()
        synchronized(retiredLock) { retired.clear() }
        unregisterSession(id)
        cleanupExecutor.execute {
            bestEffort {
                store.close()
                directory.deleteRecursively()
            }
        }
    }

    /**
     * Compatibility alias for callers that only stop the loopback session.
     * Deletion is still scheduled off the calling thread.
     */
    fun stop() = close()

    private fun publish(chunk: ByteArray, seconds: Double) {
        val index = sequence.incrementAndGet() - 1
        val name = "seg_$index.ts"
        store.put(name, chunk)
        written.add(name)
        window.onSegmentPublished()
        val clamped = seconds.coerceAtLeast(0.04)
        val evicted = ring.add(
            TimeshiftSegment(
                sequence = index,
                name = name,
                bytes = chunk.size.toLong(),
                seconds = clamped,
            ),
        )
        val now = System.currentTimeMillis()
        val expired = synchronized(retiredLock) {
            evicted.forEach { retired.addLast(Retired(it.name, now + EVICTED_SEGMENT_GRACE_MS)) }
            val due = ArrayList<String>()
            while (retired.isNotEmpty() && retired.first().expiresAt <= now) {
                due.add(retired.removeFirst().name)
            }
            due
        }
        if (expired.isNotEmpty()) {
            val present = written.remove(expired)
            present.forEach { stale -> bestEffort { store.remove(stale) } }
        }
        publishedSeconds += clamped
        onEdge?.invoke(publishedSeconds)
    }

    companion object {
        /** How long an evicted segment is kept, so a racing request is not a 404. */
        const val EVICTED_SEGMENT_GRACE_MS = 10_000L

        private val activeIds = ConcurrentHashMap.newKeySet<String>()
        private val registryLock = Any()

        fun newSessionId(): String = UUID.randomUUID().toString().replace("-", "")

        fun sessionsRoot(cacheDir: File): File = File(cacheDir, SegmentStore.TIMESHIFT_DIR)

        /**
         * Deletes session directories left behind by a killed process. Called at
         * startup off the main thread; active sessions in this process are kept.
         */
        fun reapOrphans(cacheDir: File, activeSessionIds: Set<String> = emptySet()): Int {
            val root = sessionsRoot(cacheDir)
            synchronized(registryLock) {
                val keep = activeSessionIds + activeIds
                val children = root.listFiles() ?: return 0
                var deleted = 0
                children.forEach { child ->
                    if (child.name !in keep) {
                        if (child.deleteRecursively()) deleted++
                    }
                }
                return deleted
            }
        }

        private fun registerSession(sessionId: String) {
            synchronized(registryLock) { activeIds.add(sessionId) }
        }

        private fun unregisterSession(sessionId: String) {
            synchronized(registryLock) { activeIds.remove(sessionId) }
        }
    }
}

/**
 * What the player needs to know about a timeshift session when choosing a
 * source: the loopback playlist, the real upstream, and whether the proxy can
 * actually serve its window.
 */
data class TimeshiftSource(
    val playlistUrl: String,
    val upstreamUrl: String,
    val state: LiveWindow,
    val hasSegments: Boolean,
) {
    /**
     * While the window can still grow (connecting or live) the proxy is the
     * source: the loopback playlist is the one upstream connection. A closed
     * window (ended or failed) is only worth opening while it still holds
     * segments to drain; with none, no segment can ever arrive, so the player
     * opens the real upstream attempt and the ladder can try the real
     * alternative URLs.
     */
    val servesProxy: Boolean
        get() = when (state) {
            LiveWindow.Connecting, LiveWindow.Live -> true
            LiveWindow.Ended, LiveWindow.Failed -> hasSegments
            LiveWindow.Stopped -> false
        }
}

/**
 * True when the loopback proxy answered 404 for a URL under its own playlist.
 *
 * The ring only lists segments it still holds, but a player can still be
 * reading an older playlist: the segment is evicted, its retire grace runs out
 * and the file is deleted before the request lands. The window itself is
 * healthy, so this is not a source failure: reloading the playlist (which lists
 * only present segments) is the recovery, not the attempt ladder.
 */
internal fun isRetiredTimeshiftSegment(
    responseCode: Int,
    failedUrl: String?,
    playlistUrl: String?,
): Boolean {
    if (responseCode != 404) return false
    val failed = failedUrl ?: return false
    val playlist = playlistUrl ?: return false
    return failed.startsWith("${playlist.substringBeforeLast('/')}/")
}

private val timeshiftCleanupExecutor: Executor =
    Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "timeshift-cleanup").apply { isDaemon = true }
    }
