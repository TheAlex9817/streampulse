package com.iptvplayer.core.data.importer

import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.local.EpgStaging
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.parser.XmltvParser
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.remote.DownloadMeta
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
 * A playlist can declare several guide sources (an M3U header often lists
 * more than one). They are imported one after another into the same window,
 * which is cleared once before the first source is parsed.
 *
 * Programmes are written in batches while the guide is still being parsed, so a
 * 200 MB file never has to fit in memory. Re-syncing is idempotent and a
 * programme whose start the provider moved is a single row again, not two.
 */
@Singleton
class EpgImporter @Inject constructor(
    private val db: AppDatabase,
    private val downloads: HttpDownloads,
    private val settings: SettingsRepository,
) {

    suspend fun sync(playlist: Playlist, urlOverride: String? = null): EpgSyncResult {
        val sources = urlOverride?.takeIf { it.isNotBlank() }?.let { listOf(it) } ?: playlist.epgSources()
        if (sources.isEmpty()) throw IOException("This playlist has no EPG source configured")

        val snapshot = settings.settings.first()
        val now = System.currentTimeMillis()
        val windowStart = now - snapshot.keepEpgHistoryHours * HOUR_MS
        val windowEnd = now + snapshot.epgDaysToKeep * DAY_MS

        val parser = XmltvParser(preferredLanguages = preferredLanguages(snapshot.preferredAudioLanguage))
        val buffer = ArrayList<EpgProgram>(BATCH_SIZE)
        // The new guide is built in a staging table and swapped in only when the
        // parse finishes: the old guide stays readable the whole time, and a
        // cancelled sync leaves it exactly as it was.
        val staging = EpgStaging(db)
        staging.clear(playlist.id)

        // The parser callback cannot suspend and the download must not sit
        // inside a Room transaction (that would hold the write lock over the
        // network), so each batch lands in staging as it is parsed.
        fun flush(batches: ArrayList<EpgProgram>) {
            if (batches.isEmpty()) return
            val chunk = ArrayList(batches)
            batches.clear()
            runBlocking { staging.append(chunk) }
        }

        var programmes = 0
        var skipped = 0
        var notModified = 0
        var primaryNotModified = false
        var pendingMeta: DownloadMeta? = null
        // Only the first failure can ever be thrown (when no source produced
        // anything); keeping the whole list was dead bookkeeping.
        var firstFailure: Throwable? = null
        // Conditional GET is per URL: the stored validator belongs to the primary
        // source and cannot be sent for another. Extras go unconditional, but the
        // big download — the one that matters — is still skipped when unchanged.
        val primary = sources.first()

        for (url in sources) {
            // Everything this source stages lives after this watermark, so a
            // source that fails halfway can be removed without the rows of the
            // sources that succeeded.
            val mark = staging.mark(playlist.id)
            try {
                val conditional = url == primary
                val outcome = downloads.open(
                    url = url,
                    etag = if (conditional) playlist.epgEtag else null,
                    lastModified = if (conditional) playlist.epgLastModified else null,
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
                when (outcome) {
                    is DownloadOutcome.NotModified -> {
                        if (conditional) primaryNotModified = true
                        notModified++
                    }
                    is DownloadOutcome.Loaded -> {
                        flush(buffer)
                        programmes += outcome.value.programmes
                        skipped += outcome.value.skipped
                        if (conditional) pendingMeta = outcome.meta
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) {
                    // Nothing was swapped: drop the staged rows and keep the
                    // guide the viewer already had.
                    staging.clear(playlist.id)
                    throw e
                }
                // Rows parsed from a broken source (buffered or already staged)
                // must never be part of the guide that gets swapped in.
                buffer.clear()
                staging.discardAfter(playlist.id, mark)
                if (firstFailure == null) firstFailure = e
            }
        }

        // One broken source must not throw away what the others wrote; only a
        // sync with nothing usable is a failure.
        val failure = firstFailure
        if (failure != null && programmes == 0 && notModified == 0) {
            staging.clear(playlist.id)
            throw failure
        }

        if (notModified == sources.size) {
            // The guide has not changed: keep the stored rows and validators.
            staging.clear(playlist.id)
            return EpgSyncResult(
                programmes = 0,
                channels = db.epgDao().epgChannelCount(playlist.id, now),
                skipped = 0,
                notModified = true,
            )
        }

        when {
            primaryNotModified -> {
                // The primary rows are still the live ones on disk; merge only
                // the extra sources' rows instead of replacing the window.
                if (programmes > 0) {
                    staging.merge(playlist.id)
                } else {
                    staging.clear(playlist.id)
                }
            }
            // Swap only when there is something to swap: an empty answer must
            // not delete the guide the viewer already has.
            programmes > 0 -> staging.swap(playlist.id, windowStart, windowEnd)
            else -> staging.clear(playlist.id)
        }
        // Validators describe the source that is now in the guide; storing
        // them before the swap would make a failed swap look current.
        if (programmes > 0) {
            pendingMeta?.let { meta ->
                db.playlistDao().updateEpgValidators(
                    playlist.id,
                    meta.etag,
                    meta.lastModified,
                )
            }
        }
        db.epgDao().pruneBefore(windowStart)
        val stored = db.epgDao().programCount(playlist.id)
        db.playlistDao().updateEpgCount(playlist.id, stored)

        return EpgSyncResult(
            programmes = programmes,
            channels = db.epgDao().epgChannelCount(playlist.id, now),
            skipped = skipped,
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
