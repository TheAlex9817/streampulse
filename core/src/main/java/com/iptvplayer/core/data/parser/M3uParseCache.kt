package com.iptvplayer.core.data.parser

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * Disk cache for a parsed M3U playlist.
 *
 * The import path already short-circuits on an unchanged download (etag /
 * last-modified), so this cache is a second line of defence for the case where
 * the bytes are re-fetched but parse them again would be wasteful, or for
 * callers that want to skip parsing entirely.
 *
 * Keys are hashed to a safe file name; entries are stored as JSON.
 */
class M3uParseCache(private val directory: File) {

    private val json = Json { ignoreUnknownKeys = true }

    init {
        directory.mkdirs()
    }

    fun read(key: String): List<M3uEntry>? {
        val file = fileFor(key)
        if (!file.exists()) return null
        return runCatching {
            json.decodeFromString<CachedPlaylist>(file.readText()).entries
        }.getOrNull()
    }

    fun write(key: String, entries: List<M3uEntry>) {
        val file = fileFor(key)
        runCatching {
            // Write to a sibling and rename: a concurrent read never sees a
            // half-written cache file (POSIX rename is atomic).
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(json.encodeToString(CachedPlaylist(entries)))
            if (!temp.renameTo(file)) {
                file.writeText(temp.readText())
                temp.delete()
            }
        }
    }

    fun invalidate(key: String) {
        fileFor(key).delete()
    }

    private fun fileFor(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(directory, "$digest.m3u.json")
    }

    @Serializable
    private data class CachedPlaylist(val entries: List<M3uEntry>)
}