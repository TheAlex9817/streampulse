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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
                // Parser on IO produces batches into a bounded channel; one
                // writer coroutine owns staging, so parsing and writing overlap
                // without holding the database transaction over the network.
                val batches = Channel<List<EpgProgram>>(capacity = CHANNEL_CAPACITY)
                val outcome = coroutineScope {
                    val writer = launch(Dispatchers.IO) {
                        try {
                            for (batch in batches) staging.append(batch)
                        } catch (t: Throwable) {
                            batches.close(t)
                            throw t
                        }
                    }
                    try {
                        val result = downloads.open(
                            url = url,
                            etag = if (conditional) playlist.epgEtag else null,
                            lastModified = if (conditional) playlist.epgLastModified else null,
                        ) { input ->
                            val stats = parser.parse(input, windowStart, windowEnd) { programme ->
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
                                if (buffer.size >= BATCH_SIZE) {
                                    val chunk = ArrayList(buffer)
                                    buffer.clear()
                                    batches.trySendBlocking(chunk).getOrThrow()
                                }
                            }
                            if (buffer.isNotEmpty()) {
                                val chunk = ArrayList(buffer)
                                buffer.clear()
                                batches.trySendBlocking(chunk).getOrThrow()
                            }
                            batches.close()
                            stats
                        }
                        batches.close()
                        writer.join()
                        result
                    } catch (e: Throwable) {
                        batches.close()
                        writer.join()
                        throw e
                    }
                }
                when (outcome) {
                    is DownloadOutcome.NotModified -> {
                        if (conditional) primaryNotModified = true
                        notModified++
                    }
                    is DownloadOutcome.Loaded -> {
                        programmes += outcome.value.programmes
                        skipped += outcome.value.skipped
                        if (conditional) pendingMeta = outcome.meta
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) {
                    // Nothing was swapped: drop the staged rows and keep the
                    // guide the viewer already had.
                    buffer.clear()
                    withContext(NonCancellable) { staging.clear(playlist.id) }
                    throw e
                }
                // Rows parsed from a broken source (buffered or already staged)
                // must never be part of the guide that gets swapped in.
                buffer.clear()
                withContext(NonCancellable) { staging.discardAfter(playlist.id, mark) }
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
                    staging.merge(playlist.id, windowStart, pendingMeta)
                } else {
                    staging.clear(playlist.id)
                }
            }
            // Swap only when there is something to swap: an empty answer must
            // not delete the guide the viewer already has.
            programmes > 0 -> staging.swap(playlist.id, windowStart, windowEnd, pendingMeta)
            else -> staging.clear(playlist.id)
        }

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
        const val CHANNEL_CAPACITY = 4
        const val HOUR_MS = 3_600_000L
        const val DAY_MS = 86_400_000L
    }
}
