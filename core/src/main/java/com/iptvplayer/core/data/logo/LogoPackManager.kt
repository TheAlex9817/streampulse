package com.iptvplayer.core.data.logo

import android.content.Context
import android.net.Uri
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.repo.CatalogRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

/** What one logo-pack import did. */
data class LogoPackResult(val files: Int = 0, val matched: Int = 0)

/**
 * Imports a logo pack: a ZIP of images named after the channels.
 *
 * Every image is extracted into app storage under its own base name (never the
 * zip path, so an entry cannot escape the folder), then matched to channels by
 * [LogoPackMatcher] and stored on each channel. Re-importing replaces the
 * previous pack.
 */
@Singleton
class LogoPackManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val catalog: CatalogRepository,
) {

    suspend fun import(uri: Uri): LogoPackResult = withContext(Dispatchers.IO) {
        // Extract into a staging folder and only swap when there is something to
        // swap: the old version wiped the previous pack first, so a corrupt or
        // empty ZIP left every channel without a logo.
        val staging = File(context.filesDir, "logo-pack.staging")
        staging.deleteRecursively()
        staging.mkdirs()
        val directory = File(context.filesDir, "logo-pack").apply { mkdirs() }

        val saved = LinkedHashMap<String, File>()
        var totalBytes = 0L
        context.contentResolver.openInputStream(uri)?.use { raw ->
            ZipInputStream(BufferedInputStream(raw)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null && saved.size < MAX_FILES && totalBytes < MAX_TOTAL_BYTES) {
                    val name = File(entry.name).name
                    val extension = name.substringAfterLast('.', "").lowercase()
                    val base = name.substringBeforeLast('.', name)
                    if (!entry.isDirectory && extension in IMAGE_EXTENSIONS &&
                        base.isNotBlank() && !name.startsWith(".") && !saved.containsKey(base)
                    ) {
                        val target = File(staging, "$base.$extension")
                        FileOutputStream(target).use { out ->
                            val buffer = ByteArray(64 * 1024)
                            var entryBytes = 0L
                            while (true) {
                                val read = zip.read(buffer)
                                if (read < 0) break
                                if (entryBytes + read > MAX_FILE_BYTES ||
                                    totalBytes + read > MAX_TOTAL_BYTES
                                ) {
                                    break
                                }
                                entryBytes += read
                                totalBytes += read
                                out.write(buffer, 0, read)
                            }
                        }
                        if (target.length() > 0) saved[base] = target else target.delete()
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } ?: return@withContext LogoPackResult()

        if (!installPack(staging, directory)) {
            // Nothing usable in the file: the current pack stays exactly as it
            // was, and so does every channel that points into it.
            staging.deleteRecursively()
            return@withContext LogoPackResult()
        }
        staging.deleteRecursively()
        // The files now live in the target folder, so the map has to follow them.
        saved.replaceAll { _, file -> File(directory, file.name) }
        // Now the previous pack is obsolete. Forgetting the paths first means a
        // channel the new pack does not match cannot keep a dead logo.
        catalog.clearCustomLogoPaths()

        val channels = catalog.streamsOfKind(StreamKind.LIVE)
        val matched = LogoPackMatcher.match(
            logos = saved.keys.toList(),
            channels = channels.map { it.id to it.name },
        )
        matched.entries.groupBy({ it.value }, { it.key }).forEach { (base, ids) ->
            saved[base]?.let { file ->
                catalog.setCustomLogoPath(ids, Uri.fromFile(file).toString())
            }
        }
        LogoPackResult(files = saved.size, matched = matched.size)
    }

    private companion object {
        val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif")
        const val MAX_FILES = 1_000
        const val MAX_FILE_BYTES = 2L * 1024 * 1024
        const val MAX_TOTAL_BYTES = 200L * 1024 * 1024
    }
}

/**
 * Moves a validated staging folder over the live one.
 *
 * Returns false without touching [target] when staging holds no usable file — a
 * corrupt or empty ZIP must not cost the viewer the logos they already have.
 * Files are renamed inside the same filesystem, so nothing is copied.
 */
internal fun installPack(staging: File, target: File): Boolean {
    val files = staging.listFiles()?.filter { it.isFile && it.length() > 0 }.orEmpty()
    if (files.isEmpty()) return false
    target.mkdirs()
    target.listFiles()?.forEach { it.delete() }
    files.forEach { it.renameTo(File(target, it.name)) }
    return true
}
