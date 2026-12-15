package com.iptvplayer.core.data.importer

import androidx.room.withTransaction
import com.iptvplayer.core.common.RadioDetector
import com.iptvplayer.core.common.sanitizeImageUrl
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.parser.M3uEntry
import com.iptvplayer.core.data.parser.M3uHeader
import com.iptvplayer.core.data.parser.PlaylistFormat
import com.iptvplayer.core.data.prefs.OutputFormat
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.remote.CertificatePolicy
import com.iptvplayer.core.data.remote.DownloadMeta
import com.iptvplayer.core.data.remote.DownloadOutcome
import com.iptvplayer.core.data.remote.HttpDownloads
import com.iptvplayer.core.data.remote.StalkerClient
import com.iptvplayer.core.data.remote.XtreamClient
import com.iptvplayer.core.data.remote.XtreamEndpoint
import com.iptvplayer.core.data.remote.XtreamStreamInfo
import com.iptvplayer.core.data.remote.XtreamUrls
import com.iptvplayer.core.data.remote.refusedHandshake
import com.iptvplayer.core.data.remote.sslFailureMessage
import com.iptvplayer.core.data.repo.rethrowIfCancelled
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

data class ImportResult(
    val live: Int,
    val movies: Int,
    val series: Int,
    val epgUrls: List<String>,
    val notModified: Boolean = false,
) {
    val total: Int get() = live + movies + series
}

/**
 * Downloads a playlist and replaces its channel list in the database.
 *
 * The import runs in two phases:
 * 1. **Fetch/parse** (no database transaction): network, authentication and
 *    parsing happen off the writer lock and write provider rows to a spool file.
 * 2. **Apply** (one short transaction): the spool is loaded into a temp table
 *    on the pinned connection and diffed into `streams` in SQLite 3.18-safe SQL.
 *
 * The apply transaction is still whole-playlist, so a failure in any kind rolls
 * back every kind. A cancelled or failed fetch never opens the transaction, and
 * leaves the previous channels untouched.
 */
@Singleton
class PlaylistImporter @Inject constructor(
    @param:ApplicationContext private val context: android.content.Context,
    private val db: AppDatabase,
    private val downloads: HttpDownloads,
    private val xtreamClient: XtreamClient,
    private val stalkerClient: StalkerClient,
    private val settings: SettingsRepository,
    private val certificatePolicy: CertificatePolicy,
) {

    suspend fun refresh(playlist: Playlist): ImportResult {
        return try {
            val fetch = fetchPlaylist(playlist)
            val result = try {
                if (fetch.notModified) {
                    ImportResult(
                        live = playlist.liveCount,
                        movies = playlist.movieCount,
                        series = playlist.seriesCount,
                        epgUrls = fetch.epgUrls,
                        notModified = true,
                    )
                } else {
                    // Only the known staging diff is applied under the writer
                    // lock; network, authentication and parsing already finished.
                    db.withTransaction {
                        PlaylistStaging(db).apply(playlist, fetch)
                    }
                }
            } finally {
                fetch.spool?.delete()
            }
            db.playlistDao().updateImportResult(
                id = playlist.id,
                timestamp = System.currentTimeMillis(),
                error = null,
                live = result.live,
                movies = result.movies,
                series = result.series,
            )
            val discoveredEpg = result.epgUrls
            if (discoveredEpg.isNotEmpty() && discoveredEpg != playlist.epgSources()) {
                db.playlistDao().setEpgUrls(
                    playlist.id,
                    discoveredEpg.first(),
                    discoveredEpg.drop(1).joinToString("\n").takeIf { it.isNotEmpty() },
                )
            }
            result
        } catch (e: Exception) {
            // A cancelled coroutine must propagate, not be recorded as an error.
            rethrowIfCancelled(e)
            // A refused handshake has a way forward, and the playlist card is
            // the only place the viewer reads it.
            val message = if (certificatePolicy.refusedHandshake(e)) {
                sslFailureMessage()
            } else {
                e.message?.takeIf { it.isNotBlank() } ?: "The import failed"
            }
            db.playlistDao().setImportError(playlist.id, message)
            throw e
        }
    }

    private suspend fun fetchPlaylist(playlist: Playlist): ImportFetchResult =
        when (playlist.type) {
            PlaylistType.M3U -> fetchM3u(playlist)
            PlaylistType.XTREAM -> fetchXtream(playlist)
            PlaylistType.STALKER -> fetchStalker(playlist)
        }

    private suspend fun fetchXtream(playlist: Playlist): ImportFetchResult {
        val endpoint = XtreamUrls.normalise(playlist.url, playlist.username, playlist.password)
            ?: throw IOException("The server address is not valid")
        val account = xtreamClient.authenticate(endpoint)
        // The snapshot is only persisted together with the catalogue rows in the
        // apply transaction, so a later failure rolls it back like before.
        val accountCheckedAt = System.currentTimeMillis()
        val snapshot = settings.settings.first()
        val extension = if (
            snapshot.outputFormat == OutputFormat.HLS &&
            account.allowedOutputFormats.any { it.equals("m3u8", ignoreCase = true) }
        ) {
            "m3u8"
        } else {
            "ts"
        }

        val spool = ImportSpool.create(context)
        try {
            val modes = HashMap<StreamKind, ImportKindMode>()
            // Movies and series are single calls each; the episode list of each
            // series is fetched lazily by SeriesRepository when it is opened.
            modes[StreamKind.LIVE] = fetchXtreamKind(
                endpoint = endpoint,
                spool = spool,
                kind = StreamKind.LIVE,
                previousCount = playlist.liveCount,
            ) { info -> info.toDraft(endpoint, extension) }
            modes[StreamKind.MOVIE] = fetchXtreamKind(
                endpoint = endpoint,
                spool = spool,
                kind = StreamKind.MOVIE,
                previousCount = playlist.movieCount,
            ) { info -> info.toMovieDraft(endpoint) }
            modes[StreamKind.SERIES] = fetchXtreamKind(
                endpoint = endpoint,
                spool = spool,
                kind = StreamKind.SERIES,
                previousCount = playlist.seriesCount,
            ) { info -> info.toSeriesDraft() }
            spool.close()
            return ImportFetchResult(
                spool = spool,
                modes = modes,
                epgUrls = playlist.epgSources().ifEmpty { listOf(XtreamUrls.xmltvUrl(endpoint)) },
                account = account,
                accountCheckedAt = accountCheckedAt,
            )
        } catch (e: Throwable) {
            spool.delete()
            throw e
        }
    }

    private suspend fun fetchXtreamKind(
        endpoint: XtreamEndpoint,
        spool: ImportSpool,
        kind: StreamKind,
        previousCount: Int,
        toDraft: (XtreamStreamInfo) -> PlaylistDraft,
    ): ImportKindMode {
        val categories = xtreamClient.categories(endpoint, kind)
        val streams = xtreamClient.streams(endpoint, kind)
        if (streams.isEmpty()) {
            // An empty answer for a kind that used to be full is a failure, not
            // a deletion: a transient [] must not wipe the catalogue.
            if (previousCount > 0) {
                throw IOException("The provider returned no ${kind.name.lowercase()} this time")
            }
            return ImportKindMode.CLEAR
        }
        categories.forEach { category -> spool.category(kind, category.id, category.name) }
        streams.forEachIndexed { index, info ->
            spool.draft(kind, index, toDraft(info))
        }
        return ImportKindMode.REPLACE
    }

    private suspend fun fetchM3u(playlist: Playlist): ImportFetchResult {
        val spool = ImportSpool.create(context)
        try {
            val categoriesByKind = Array(StreamKind.values().size) { LinkedHashSet<String>(16) }
            val draftCounts = IntArray(StreamKind.values().size)
            var entries = 0

            fun onEntry(entry: M3uEntry) {
                val kindIndex = entry.kind.ordinal
                val categoryName = entry.group?.takeIf { it.isNotBlank() } ?: UNCATEGORISED
                if (categoriesByKind[kindIndex].add(categoryName)) {
                    spool.category(entry.kind, null, categoryName)
                }
                val draft = PlaylistDraft(
                    uid = entry.url,
                    remoteId = null,
                    name = entry.name,
                    url = entry.url,
                    logoUrl = sanitizeImageUrl(entry.logoUrl),
                    epgKey = entry.tvgId?.takeIf { it.isNotBlank() },
                    tvgName = entry.tvgName,
                    channelNumber = entry.channelNumber,
                    categoryRemoteId = null,
                    categoryName = categoryName,
                    catchupSource = entry.catchupSource,
                    catchupDays = entry.catchupDays,
                    catchupType = entry.catchupType,
                    isRadio = RadioDetector.isRadio(entry.name, entry.group, entry.url),
                )
                spool.draft(entry.kind, draftCounts[kindIndex]++, draft)
                entries++
            }

            var header = M3uHeader()
            var validators: DownloadMeta? = null
            if (playlist.url.startsWith("content://", ignoreCase = true)) {
                val uri = android.net.Uri.parse(playlist.url)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    header = PlaylistFormat.parse(input, ::onEntry)
                } ?: throw IOException("Could not open the selected file")
            } else {
                when (
                    val outcome = downloads.open(
                        url = playlist.url,
                        etag = playlist.etag,
                        lastModified = playlist.lastModified,
                    ) { input ->
                        PlaylistFormat.parse(input, ::onEntry)
                    }
                ) {
                    is DownloadOutcome.NotModified -> {
                        // Same playlist file as the last sync: don't touch the DB.
                        spool.delete()
                        return ImportFetchResult(
                            spool = null,
                            modes = emptyMap(),
                            epgUrls = playlist.epgSources(),
                            notModified = true,
                        )
                    }

                    is DownloadOutcome.Loaded -> {
                        header = outcome.value
                        validators = outcome.meta
                    }
                }
            }
            // An M3U URL answering 200 with an HTML error page parses to zero
            // entries; that must not wipe the stored channels or report success.
            if (entries == 0) throw IOException("The provider returned no channels")
            spool.close()
            val modes = HashMap<StreamKind, ImportKindMode>()
            for (kind in StreamKind.values()) {
                if (draftCounts[kind.ordinal] > 0) modes[kind] = ImportKindMode.REPLACE
            }
            return ImportFetchResult(
                spool = spool,
                modes = modes,
                epgUrls = playlist.epgSources().ifEmpty { header.epgUrls },
                validators = validators,
            )
        } catch (e: Throwable) {
            spool.delete()
            throw e
        }
    }

    private suspend fun fetchStalker(playlist: Playlist): ImportFetchResult {
        val mac = playlist.username?.takeIf { it.isNotBlank() }
            ?: throw IOException("A MAC address is required for a Stalker portal")
        val token = stalkerClient.handshake(playlist.url, mac)
        val streams = stalkerClient.liveChannels(playlist.url, token, mac)
        val spool = ImportSpool.create(context)
        try {
            var count = 0
            for (info in streams) {
                val url = extractStalkerUrl(info.cmd) ?: continue
                if (count == 0) spool.category(StreamKind.LIVE, null, "Live")
                val draft = PlaylistDraft(
                    uid = "stalker:${info.id}",
                    remoteId = info.id,
                    name = info.name,
                    url = url,
                    logoUrl = null,
                    epgKey = null,
                    tvgName = null,
                    channelNumber = null,
                    categoryRemoteId = null,
                    categoryName = "Live",
                )
                spool.draft(StreamKind.LIVE, count++, draft)
            }
            // A portal that answers but yields nothing playable must not delete
            // the previous channels either.
            if (count == 0) throw IOException("The provider returned no channels")
            spool.close()
            return ImportFetchResult(
                spool = spool,
                modes = mapOf(StreamKind.LIVE to ImportKindMode.REPLACE),
                epgUrls = emptyList(),
            )
        } catch (e: Throwable) {
            spool.delete()
            throw e
        }
    }

    /** Stalker `cmd` values are often prefixed with `ffmpeg ` or `ffrt `. */
    private fun extractStalkerUrl(cmd: String): String? {
        val trimmed = cmd.trim()
        if (trimmed.isEmpty()) return null
        val url = trimmed.substringAfter(' ', trimmed).trim()
        return url.takeIf { it.startsWith("http", ignoreCase = true) }
    }

    private fun XtreamStreamInfo.toDraft(
        endpoint: XtreamEndpoint,
        extension: String,
    ): PlaylistDraft {
        val url = XtreamUrls.liveStreamUrl(endpoint, id, extension)
        // A panel that flags an archive but reports zero days cannot say how far
        // back it goes: offering one day invents an archive the viewer cannot use.
        val availableArchiveDays = catchupDaysOf(supportsArchive, archiveDays)
        val hasArchive = availableArchiveDays > 0
        return PlaylistDraft(
            uid = "live:$id",
            remoteId = id,
            name = name,
            url = url,
            logoUrl = sanitizeImageUrl(iconUrl),
            // Panels that do not declare epg_channel_id use the stream id as the
            // XMLTV channel id, so this fallback is what makes the guide match.
            epgKey = epgChannelId?.takeIf { it.isNotBlank() } ?: id,
            tvgName = null,
            channelNumber = channelNumber,
            categoryRemoteId = categoryId,
            categoryName = null,
            catchupSource = if (hasArchive) {
                XtreamUrls.catchupTemplate(endpoint, id, extension)
            } else {
                null
            },
            catchupDays = availableArchiveDays,
            catchupType = if (hasArchive) "default" else null,
            isRadio = RadioDetector.isRadio(name, null, url),
        )
    }

    /** A movie plays straight from the movie endpoint of the panel. */
    private fun XtreamStreamInfo.toMovieDraft(endpoint: XtreamEndpoint) = PlaylistDraft(
        uid = "movie:$id",
        remoteId = id,
        name = name,
        url = XtreamUrls.movieStreamUrl(endpoint, id, containerExtension ?: "mp4"),
        logoUrl = sanitizeImageUrl(iconUrl),
        epgKey = null,
        tvgName = null,
        channelNumber = null,
        categoryRemoteId = categoryId,
        categoryName = null,
    )

    /**
     * An Xtream series row is only a folder: the panel publishes no playable URL
     * for the series itself, so [url] stays empty and SeriesRepository builds the
     * episode URLs once the user opens it.
     */
    private fun XtreamStreamInfo.toSeriesDraft() = PlaylistDraft(
        uid = "series:$id",
        remoteId = id,
        name = name,
        url = "",
        logoUrl = sanitizeImageUrl(iconUrl),
        epgKey = null,
        tvgName = null,
        channelNumber = null,
        categoryRemoteId = categoryId,
        categoryName = null,
    )

    private companion object {
        const val UNCATEGORISED = "Uncategorised"
    }
}

/** Days of catch-up a panel really offers: a flag without a duration is none. */
internal fun catchupDaysOf(supportsArchive: Boolean, archiveDays: Int): Int =
    if (supportsArchive && archiveDays > 0) archiveDays else 0
