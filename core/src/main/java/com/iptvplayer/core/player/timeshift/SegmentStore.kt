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
    private val map = LinkedHashMap<String, ByteArray>()

    override fun put(name: String, bytes: ByteArray) {
        map[name] = bytes
    }

    override fun get(name: String): ByteArray? = map[name]

    override fun remove(name: String) {
        map.remove(name)
    }

    override fun clear() {
        map.clear()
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
