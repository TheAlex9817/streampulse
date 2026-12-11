package com.iptvplayer.core.player.timeshift

import java.io.File

/**
 * Where the segments of the ring live.
 *
 * Disk survives a channel change and keeps the heap small; memory is faster and
 * cheaper on a box with slow storage. The proxy does not care which one it is.
 */
interface SegmentStore {
    fun put(name: String, bytes: ByteArray)

    fun get(name: String): ByteArray?

    fun remove(name: String)

    fun clear()
}

/** The RAM variant: segments stay in the heap until the ring evicts them. */
class MemorySegmentStore : SegmentStore {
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
}

/** The disk variant: one file per segment under the cache directory. */
class DiskSegmentStore(private val directory: File) : SegmentStore {

    init {
        directory.mkdirs()
    }

    override fun put(name: String, bytes: ByteArray) {
        File(directory, name).writeBytes(bytes)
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
}
