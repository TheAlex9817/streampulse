package com.iptvplayer.core.player

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class PersistedSource(
    val key: String,
    val stats: SourceStats,
)

@Serializable
private data class PersistedStream(
    val streamId: Long,
    val sources: List<PersistedSource>,
)

@Serializable
private data class PersistedHistory(
    val version: Int = 1,
    val streams: List<PersistedStream> = emptyList(),
)

/**
 * Bounded local memory of how each equivalent live source behaved.
 *
 * One instance belongs to one profile/playlist scope: the session points it at
 * a scope-specific file, so a profile or playlist never reads another one's
 * history. Only SHA-256 keys, counters and measured quality are written: no
 * source URL, token or credential ever reaches disk. The file is small and
 * capped by streams and sources per stream.
 *
 * The constructor never touches disk and [record] updates memory synchronously
 * without I/O inside the lock; a single coalescing background writer persists
 * the latest bounded snapshot outside the lock. Rapid observations collapse
 * into one pending write instead of growing an unbounded queue.
 */
class SourceHistory(
    private val file: File,
    private val maxStreams: Int = DEFAULT_MAX_STREAMS,
    private val maxSourcesPerStream: Int = DEFAULT_MAX_SOURCES_PER_STREAM,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val executor: Executor = sharedHistoryExecutor,
    private val writeText: (File, String) -> Unit = ::writeAtomically,
) {
    private val lock = Any()
    private val streams: MutableMap<Long, MutableMap<String, SourceStats>> = mutableMapOf()
    private var dirty = false
    private var persistQueued = false

    /** History for one source URL of one stream, or null when never observed. */
    fun stats(streamId: Long, url: String): SourceStats? = synchronized(lock) {
        streams[streamId]?.get(SourceStability.key(url))
    }

    /** Copy of every source row stored for a stream. */
    fun snapshot(streamId: Long): Map<String, SourceStats> = synchronized(lock) {
        streams[streamId]?.toMap() ?: emptyMap()
    }

    /**
     * Records one actual playback observation. Memory is updated before this
     * returns so ranking and the info panel see it immediately; persistence is
     * coalesced onto the background writer and never blocks the caller.
     */
    fun record(
        streamId: Long,
        observation: SourceObservation,
        nowMs: Long = this.nowMs(),
    ): SourceStats {
        val key = SourceStability.key(observation.url)
        var schedule = false
        val result: SourceStats
        synchronized(lock) {
            val old = streams[streamId]?.get(key) ?: SourceStats()
            val applied = SourceStability.apply(old, observation)
            if (applied == old) return old
            val stamped = applied.copy(updatedAt = nowMs)
            val sources = streams.getOrPut(streamId) { mutableMapOf() }
            sources[key] = stamped
            pruneSources(sources)
            pruneStreams()
            dirty = true
            result = stamped
            if (!persistQueued) {
                persistQueued = true
                schedule = true
            }
        }
        if (schedule) schedulePersist()
        return result
    }

    private fun schedulePersist() {
        try {
            executor.execute { persistLoop() }
        } catch (_: Throwable) {
            // Keep the dirty in-memory state; the next observation retries.
            synchronized(lock) { persistQueued = false }
        }
    }

    private fun persistLoop() {
        while (true) {
            val snapshot: PersistedHistory
            synchronized(lock) {
                if (!dirty) {
                    persistQueued = false
                    return
                }
                snapshot = snapshotLocked()
                dirty = false
            }
            val written = try {
                val text = json.encodeToString(PersistedHistory.serializer(), snapshot)
                writeText(file, text)
                true
            } catch (_: Throwable) {
                false
            }
            if (!written) {
                synchronized(lock) {
                    dirty = true
                    persistQueued = false
                }
                return
            }
        }
    }

    private fun snapshotLocked(): PersistedHistory = PersistedHistory(
        streams = streams.map { (streamId, sources) ->
            PersistedStream(
                streamId = streamId,
                sources = sources.map { (key, stats) -> PersistedSource(key, stats) },
            )
        },
    )

    private fun pruneSources(sources: MutableMap<String, SourceStats>) {
        val limit = maxSourcesPerStream.coerceAtLeast(1)
        if (sources.size <= limit) return
        val keep = sources.entries
            .sortedByDescending { it.value.updatedAt }
            .take(limit)
            .map { it.key to it.value }
        sources.clear()
        keep.forEach { (key, stats) -> sources[key] = stats }
    }

    private fun pruneStreams() {
        val limit = maxStreams.coerceAtLeast(1)
        if (streams.size <= limit) return
        val keep = streams.entries
            .sortedByDescending { entry -> entry.value.values.maxOfOrNull { it.updatedAt } ?: 0L }
            .take(limit)
            .map { it.key to it.value }
        streams.clear()
        keep.forEach { (streamId, sources) -> streams[streamId] = sources }
    }

    private fun loadFromDisk() {
        val loaded = if (!file.exists()) {
            mutableMapOf()
        } else {
            runCatching {
                val parsed = json.decodeFromString(PersistedHistory.serializer(), file.readText())
                val result = mutableMapOf<Long, MutableMap<String, SourceStats>>()
                for (stream in parsed.streams) {
                    val sources = stream.sources
                        .filter { isOpaqueKey(it.key) }
                        .sortedByDescending { it.stats.updatedAt }
                        .take(maxSourcesPerStream.coerceAtLeast(1))
                        .associateTo(mutableMapOf()) { it.key to it.stats }
                    if (sources.isNotEmpty()) result[stream.streamId] = sources
                }
                result.entries
                    .sortedByDescending { entry -> entry.value.values.maxOfOrNull { it.updatedAt } ?: 0L }
                    .take(maxStreams.coerceAtLeast(1))
                    .associateTo(mutableMapOf()) { it.key to it.value }
            }.getOrElse { mutableMapOf() }
        }
        synchronized(lock) {
            streams.clear()
            streams.putAll(loaded)
            dirty = false
        }
    }

    private fun isOpaqueKey(key: String): Boolean =
        key.length == 64 && key.all { it in '0'..'9' || it in 'a'..'f' }

    companion object {
        /** Loads persisted history off the caller thread. */
        suspend fun open(
            file: File,
            maxStreams: Int = DEFAULT_MAX_STREAMS,
            maxSourcesPerStream: Int = DEFAULT_MAX_SOURCES_PER_STREAM,
            nowMs: () -> Long = { System.currentTimeMillis() },
            executor: Executor = sharedHistoryExecutor,
            writeText: (File, String) -> Unit = ::writeAtomically,
        ): SourceHistory = withContext(Dispatchers.IO) {
            SourceHistory(file, maxStreams, maxSourcesPerStream, nowMs, executor, writeText).apply {
                loadFromDisk()
            }
        }

        private const val DEFAULT_MAX_STREAMS = 64
        private const val DEFAULT_MAX_SOURCES_PER_STREAM = 12
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}

private val sharedHistoryExecutor: Executor = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "source-history-writer").apply { isDaemon = true }
}

private fun writeAtomically(file: File, text: String) {
    val target = file.toPath()
    val temp = File(file.parentFile, "${file.name}.tmp").toPath()
    try {
        file.parentFile?.mkdirs()
        Files.write(temp, text.toByteArray())
        try {
            Files.move(
                temp,
                target,
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Throwable) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING)
        }
    } catch (error: Throwable) {
        try {
            Files.deleteIfExists(temp)
        } catch (_: Throwable) {
            // Best effort cleanup of the temporary file.
        }
        throw error
    }
}
