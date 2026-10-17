package com.iptvplayer.core.data.importer

import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.parser.XmltvParser
import com.iptvplayer.core.data.prefs.SettingsRepository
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
)

/**
 * Downloads and stores the XMLTV guide of a playlist.
 *
 * Programmes are written in batches while the guide is still being parsed, so a
 * 200 MB file never has to fit in memory. Rows are matched on
 * (playlist, channel, start time), which makes re-syncing idempotent.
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

        val stats = downloads.open(url) { input ->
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
        flush(buffer)

        db.epgDao().pruneBefore(windowStart)
        val stored = db.epgDao().programCount(playlist.id)
        db.playlistDao().updateEpgCount(playlist.id, stored)

        return EpgSyncResult(
            programmes = stats.programmes,
            channels = db.epgDao().epgChannelCount(playlist.id, now),
            skipped = stats.skipped,
        )
    }

    /**
     * Called from inside the SAX callback, which cannot suspend. Blocking here is
     * safe: the whole sync already runs on a background IO thread and Room writes
     * on its own executor.
     */
    private fun flush(buffer: ArrayList<EpgProgram>) {
        if (buffer.isEmpty()) return
        val chunk = ArrayList(buffer)
        buffer.clear()
        runBlocking {
            db.epgDao().insertPrograms(chunk)
        }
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
