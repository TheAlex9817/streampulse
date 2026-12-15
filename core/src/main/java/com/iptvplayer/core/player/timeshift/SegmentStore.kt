package com.iptvplayer.core.player.timeshift

import com.iptvplayer.core.data.prefs.TimeshiftStorage
import java.io.File

/**
 * Where the segments of the ring live.
 *
 * Disk survives a channel change and keeps the heap small; memory is faster and
 * cheaper on a box with slow storage. The proxy does not care which one it is.
 * Every session gets its own store keyed by its id: two concurrent players must
 * never clear or evict each other's segments.
 */
interface SegmentStore {
    fun put(name: String, bytes: ByteArray)

    fun get(name: String): ByteArray?

    fun remove(name: String)

    fun clear()

    /** Releases the backing storage of this session; called off the main thread. */
    fun close() = clear()

    companion object {
        /** The cache directory one session owns: `cacheDir/timeshift/<sessionId>`. */
        fun directoryFor(cacheDir: File, sessionId: String): File =
            File(File(cacheDir, TIMESHIFT_DIR), sessionId)

        fun forSession(cacheDir: File, sessionId: String, storage: TimeshiftStorage): SegmentStore =
            if (storage == TimeshiftStorage.Ram) {
                MemorySegmentStore(sessionId)
            } else {
                DiskSegmentStore(directoryFor(cacheDir, sessionId))
            }

        const val TIMESHIFT_DIR = "timeshift"
    }
}

/** The RAM variant: segments stay in the heap until the ring evicts them. */
class MemorySegmentStore(val sessionId: String? = null) : SegmentStore {
    // The proxy writes from its own thread while loopback requests read: a plain
    // LinkedHashMap would corrupt or throw under that.
    private val map = LinkedHashMap<String, ByteArray>()
    private val lock = Any()

    override fun put(name: String, bytes: ByteArray) {
        synchronized(lock) { map[name] = bytes }
    }

    override fun get(name: String): ByteArray? = synchronized(lock) { map[name] }

    override fun remove(name: String) {
        synchronized(lock) { map.remove(name) }
    }

    override fun clear() {
        synchronized(lock) { map.clear() }
    }

    fun size(): Int = synchronized(lock) { map.size }
}

/** The disk variant: one file per segment under the session's own directory. */
class DiskSegmentStore(private val directory: File) : SegmentStore {

    init {
        directory.mkdirs()
    }

    override fun put(name: String, bytes: ByteArray) {
        val file = File(directory, name)
        file.parentFile?.mkdirs()
        // The playlist only advertises the segment after put() returns; writing
        // through a sibling temp file keeps a racing reader from seeing a
        // half-written segment if the filesystem reuses the inode.
        val temporary = File(directory, "$name.part")
        temporary.writeBytes(bytes)
        if (!temporary.renameTo(file)) {
            temporary.delete()
            file.writeBytes(bytes)
        }
    }

    override fun get(name: String): ByteArray? {
        val file = File(directory, name)
        return if (file.isFile) runCatching { file.readBytes() }.getOrNull() else null
    }

    override fun remove(name: String) {
        File(directory, name).delete()
    }

    override fun clear() {
        directory.deleteRecursively()
        directory.mkdirs()
    }

    override fun close() {
        directory.deleteRecursively()
    }
}
