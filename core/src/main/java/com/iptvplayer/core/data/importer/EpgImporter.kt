package com.iptvplayer.core.data.importer

import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.parser.XmltvParser
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.remote.DownloadOutcome
import com.iptvplayer.core.data.remote.HttpDownloads
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class EpgSyncResult(
    val programmes: Int,
    val channels: Int,
    val skipped: Int,
    val notModified: Boolean = false,
)

/**
 * Downloads and stores the XMLTV guide of a playlist.
 *
 * Programmes are written in batches while the guide is still being parsed, so a
 * 200 MB file never has to fit in memory. Before the first batch of a sync is
 * stored, the playlist's rows inside the window are removed, so re-syncing is
 * idempotent and a programme whose start the provider moved is a single row
 * again, not two.
 */
@Singleton
class EpgImporter @Inject constructor(
    private val db: AppDatabase,
    private val downloads: HttpDownloads,
    private val settings: SettingsRepository,
) {

    suspend fun sync(playlist: Playlist, urlOverride: String? = null): EpgSyncResult {
        val url = (urlOverride ?: playlist.epgUrl)?.takeIf { it.isNotBlank() }
            ?: throw IOException("This playlist has no EPG source configured")

        val snapshot = settings.settings.first()
        val now = System.currentTimeMillis()
        val windowStart = now - snapshot.keepEpgHistoryHours * HOUR_MS
        val windowEnd = now + snapshot.epgDaysToKeep * DAY_MS

        val parser = XmltvParser(preferredLanguages = preferredLanguages(snapshot.preferredAudioLanguage))
        val buffer = ArrayList<EpgProgram>(BATCH_SIZE)
        var windowCleared = false

        // The parser callback cannot suspend and the download must not sit
        // inside a Room transaction (that would hold the write lock over the
        // network), so the clear-and-insert is split at the first flush instead.
        fun flush(batches: ArrayList<EpgProgram>) {
            if (batches.isEmpty()) return
            if (!windowCleared) {
                runBlocking {
                    db.epgDao().deleteWindowForPlaylist(playlist.id, windowStart, windowEnd)
                }
                windowCleared = true
            }
            val chunk = ArrayList(batches)
            batches.clear()
            runBlocking {
                db.epgDao().insertPrograms(chunk)
            }
        }

        val outcome = try {
            downloads.open(
                url = url,
                etag = playlist.epgEtag,
                lastModified = playlist.epgLastModified,
            ) { input ->
                parser.parse(input, windowStart, windowEnd) { programme ->
                buffer += EpgProgram(
                    playlistId = playlist.id,
                    xmltvChannelId = programme.channelId,
                    title = programme.title,
                    subtitle = programme.subtitle,
                    description = programme.description,
                    startUtc = programme.startUtc,
                    endUtc = programme.endUtc,
                    category = programme.category,
                    rating = programme.rating,
                    episodeNumber = programme.episodeNumber,
                    iconUrl = programme.iconUrl,
                    isNew = programme.isNew,
                )
                if (buffer.size >= BATCH_SIZE) flush(buffer)
                }
            }
        } catch (e: Exception) {
            // A download that dies midway leaves a half-written guide: the
            // window was already cleared before the first batch. Remove what
            // this sync wrote so the viewer sees no guide instead of half of
            // one, and the next sync repopulates it.
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (windowCleared) {
                runBlocking { db.epgDao().deleteWindowForPlaylist(playlist.id, windowStart, windowEnd) }
            }
            throw e
        }

        if (outcome is DownloadOutcome.NotModified) {
            // The guide has not changed: keep the stored rows and validators.
            return EpgSyncResult(
                programmes = 0,
                channels = db.epgDao().epgChannelCount(playlist.id, now),
                skipped = 0,
                notModified = true,
            )
        }
        flush(buffer)

        val loaded = outcome as DownloadOutcome.Loaded
        db.playlistDao().updateEpgValidators(
            playlist.id,
            loaded.meta.etag,
            loaded.meta.lastModified,
        )

        db.epgDao().pruneBefore(windowStart)
        val stored = db.epgDao().programCount(playlist.id)
        db.playlistDao().updateEpgCount(playlist.id, stored)

        return EpgSyncResult(
            programmes = loaded.value.programmes,
            channels = db.epgDao().epgChannelCount(playlist.id, now),
            skipped = loaded.value.skipped,
        )
    }

    private fun preferredLanguages(configured: String): List<String> {
        val device = Locale.getDefault().language.lowercase()
        return listOf(configured.lowercase(), device, "en")
            .filter { it.isNotBlank() }
            .distinct()
    }

    private companion object {
        const val BATCH_SIZE = 1000
        const val HOUR_MS = 3_600_000L
        const val DAY_MS = 86_400_000L
    }
}
