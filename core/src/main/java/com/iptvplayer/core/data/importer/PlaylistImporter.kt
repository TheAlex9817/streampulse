package com.iptvplayer.core.data.importer

import androidx.room.withTransaction
import com.iptvplayer.core.common.sanitizeImageUrl
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.parser.M3uEntry
import com.iptvplayer.core.common.RadioDetector
import com.iptvplayer.core.data.parser.PlaylistFormat
import com.iptvplayer.core.data.prefs.OutputFormat
import com.iptvplayer.core.data.prefs.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import com.iptvplayer.core.data.remote.CertificatePolicy
import com.iptvplayer.core.data.remote.DownloadOutcome
import com.iptvplayer.core.data.remote.HttpDownloads
import com.iptvplayer.core.data.remote.refusedHandshake
import com.iptvplayer.core.data.remote.sslFailureMessage
import com.iptvplayer.core.data.remote.XtreamCategory
import com.iptvplayer.core.data.remote.StalkerClient
import com.iptvplayer.core.data.remote.XtreamClient
import com.iptvplayer.core.data.remote.XtreamEndpoint
import com.iptvplayer.core.data.remote.XtreamStreamInfo
import com.iptvplayer.core.data.remote.XtreamUrls
import com.iptvplayer.core.data.repo.rethrowIfCancelled
import kotlinx.coroutines.flow.first
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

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
 * The import is transactional per content kind: if the download or the parse
 * fails halfway, the previous channels stay in place and the playlist is only
 * flagged with an error message.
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
            // One transaction for the whole playlist: LIVE, MOVIE and SERIES
            // used to commit separately, so a failure in the second left the
            // first replaced and the card showing an error over new rows.
            val result = db.withTransaction {
                when (playlist.type) {
                    PlaylistType.M3U -> importM3u(playlist)
                    PlaylistType.XTREAM -> importXtream(playlist)
                    PlaylistType.STALKER -> importStalker(playlist)
                }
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

    private suspend fun importXtream(playlist: Playlist): ImportResult {
        val endpoint = XtreamUrls.normalise(playlist.url, playlist.username, playlist.password)
            ?: throw IOException("The server address is not valid")
        val account = xtreamClient.authenticate(endpoint)
        // The account data is the only way to explain a later refusal.
        db.playlistDao().setAccountSnapshot(
            id = playlist.id,
            status = account.status,
            expiresAt = account.expiresAtEpochSeconds,
            maxConnections = account.maxConnections,
            activeConnections = account.activeConnections,
            trial = account.isTrialAccount,
            checkedAt = System.currentTimeMillis(),
        )
        val snapshot = settings.settings.first()
        val extension = if (
            snapshot.outputFormat == OutputFormat.HLS &&
            account.allowedOutputFormats.any { it.equals("m3u8", ignoreCase = true) }
        ) {
            "m3u8"
        } else {
            "ts"
        }

        val categories = xtreamClient.categories(endpoint, StreamKind.LIVE)
        val streams = xtreamClient.streams(endpoint, StreamKind.LIVE)
        val liveCount = if (streams.isEmpty()) emptyKind(playlist, StreamKind.LIVE, playlist.liveCount) else replaceStreams(
            playlistId = playlist.id,
            kind = StreamKind.LIVE,
            drafts = streams.map { info -> info.toDraft(endpoint, extension) },
            remoteCategories = categories,
        )

        // Movies and series are single calls each, so they import in the same
        // pass; the episode list of each series is a call per series and is
        // therefore fetched lazily by SeriesRepository when it is opened.
        val movieCategories = xtreamClient.categories(endpoint, StreamKind.MOVIE)
        val movieStreams = xtreamClient.streams(endpoint, StreamKind.MOVIE)
        val movieCount = if (movieStreams.isEmpty()) emptyKind(playlist, StreamKind.MOVIE, playlist.movieCount) else replaceStreams(
            playlistId = playlist.id,
            kind = StreamKind.MOVIE,
            drafts = movieStreams.map { info -> info.toMovieDraft(endpoint) },
            remoteCategories = movieCategories,
        )

        val seriesCategories = xtreamClient.categories(endpoint, StreamKind.SERIES)
        val seriesStreams = xtreamClient.streams(endpoint, StreamKind.SERIES)
        val seriesCount = if (seriesStreams.isEmpty()) emptyKind(playlist, StreamKind.SERIES, playlist.seriesCount) else replaceStreams(
            playlistId = playlist.id,
            kind = StreamKind.SERIES,
            drafts = seriesStreams.map { info -> info.toSeriesDraft() },
            remoteCategories = seriesCategories,
        )

        return ImportResult(
            live = liveCount,
            movies = movieCount,
            series = seriesCount,
            epgUrls = playlist.epgSources().ifEmpty { listOf(XtreamUrls.xmltvUrl(endpoint)) },
        )
    }

    private suspend fun importM3u(playlist: Playlist): ImportResult {
        val entries = ArrayList<M3uEntry>(1024)
        val header = if (playlist.url.startsWith("content://", ignoreCase = true)) {
            val uri = android.net.Uri.parse(playlist.url)
            context.contentResolver.openInputStream(uri)?.use { input ->
                PlaylistFormat.parse(input) { entries += it }
            } ?: throw IOException("Could not open the selected file")
        } else {
            when (
                val outcome = downloads.open(
                    url = playlist.url,
                    etag = playlist.etag,
                    lastModified = playlist.lastModified,
                ) { input ->
                    PlaylistFormat.parse(input) { entries += it }
                }
            ) {
                is DownloadOutcome.NotModified -> {
                    // Same playlist file as the last sync: don't touch the DB.
                    return ImportResult(
                        live = playlist.liveCount,
                        movies = playlist.movieCount,
                        series = playlist.seriesCount,
                        epgUrls = playlist.epgSources(),
                        notModified = true,
                    )
                }

                is DownloadOutcome.Loaded -> {
                    db.playlistDao().updateValidators(
                        playlist.id,
                        outcome.meta.etag,
                        outcome.meta.lastModified,
                    )
                    outcome.value
                }
            }
        }
        val byKind = entries.groupBy { it.kind }
        // An M3U URL answering 200 with an HTML error page parses to zero
        // entries; that must not wipe the stored channels or report success.
        if (entries.isEmpty()) throw IOException("The provider returned no channels")
        val liveCount = importEntries(playlist.id, StreamKind.LIVE, byKind[StreamKind.LIVE].orEmpty())
        val movieCount = importEntries(playlist.id, StreamKind.MOVIE, byKind[StreamKind.MOVIE].orEmpty())
        val seriesCount = importEntries(playlist.id, StreamKind.SERIES, byKind[StreamKind.SERIES].orEmpty())
        return ImportResult(
            live = liveCount,
            movies = movieCount,
            series = seriesCount,
            epgUrls = playlist.epgSources().ifEmpty { header.epgUrls },
        )
    }

    private suspend fun importStalker(playlist: Playlist): ImportResult {
        val mac = playlist.username?.takeIf { it.isNotBlank() }
            ?: throw IOException("A MAC address is required for a Stalker portal")
        val token = stalkerClient.handshake(playlist.url, mac)
        val streams = stalkerClient.liveChannels(playlist.url, token, mac)
        val drafts = streams.mapNotNull { info ->
            val url = extractStalkerUrl(info.cmd) ?: return@mapNotNull null
            StreamDraft(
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
        }
        // A portal that answers but yields nothing playable must not delete the
        // previous channels either.
        if (drafts.isEmpty()) throw IOException("The provider returned no channels")
        val liveCount = replaceStreams(playlist.id, StreamKind.LIVE, drafts)
        return ImportResult(live = liveCount, movies = 0, series = 0, epgUrls = emptyList())
    }

    /** Stalker `cmd` values are often prefixed with `ffmpeg ` or `ffrt `. */
    private fun extractStalkerUrl(cmd: String): String? {
        val trimmed = cmd.trim()
        if (trimmed.isEmpty()) return null
        val url = trimmed.substringAfter(' ', trimmed).trim()
        return url.takeIf { it.startsWith("http", ignoreCase = true) }
    }

    /**
     * File order is preserved: providers curate it (usually by channel number) and
     * users expect the channel list to look like the playlist they were given.
     */
    private suspend fun importEntries(
        playlistId: Long,
        kind: StreamKind,
        entries: List<M3uEntry>,
    ): Int {
        if (entries.isEmpty()) return 0
        val seen = HashSet<String>(entries.size)
        val drafts = entries.mapNotNull { entry ->
            if (!seen.add(entry.url)) return@mapNotNull null
            StreamDraft(
                uid = entry.url,
                remoteId = null,
                name = entry.name,
                url = entry.url,
                logoUrl = sanitizeImageUrl(entry.logoUrl),
                epgKey = entry.tvgId?.takeIf { it.isNotBlank() },
                tvgName = entry.tvgName,
                channelNumber = entry.channelNumber,
                categoryRemoteId = null,
                categoryName = entry.group?.takeIf { it.isNotBlank() } ?: UNCATEGORISED,
                catchupSource = entry.catchupSource,
                catchupDays = entry.catchupDays,
                catchupType = entry.catchupType,
                isRadio = RadioDetector.isRadio(entry.name, entry.group, entry.url),
            )
        }
        return replaceStreams(playlistId, kind, drafts)
    }

    private suspend fun replaceStreams(
        playlistId: Long,
        kind: StreamKind,
        drafts: List<StreamDraft>,
        remoteCategories: List<XtreamCategory> = emptyList(),
    ): Int {
        // An import that parsed to nothing must not delete-and-replace: the
        // previous rows stay and the caller records the failure instead.
        if (drafts.isEmpty()) throw IOException("The provider returned no channels")
        return db.withTransaction {
            val catalog = db.catalogDao()
            // Incremental refresh: update rows in place (keeping their ids and
            // cached episodes) and only delete the channels that disappeared.
            val existingByUid = catalog.streamsOfPlaylist(playlistId, kind).associateBy { it.uid }
            val overrides = db.epgOverrideDao().byPlaylist(playlistId).associateBy { it.uid }

            val idByRemoteCategory = HashMap<String, Long>()
            val idByName = HashMap<String, Long>()
            var categoryOrder = 0

            // Categories the provider itself listed keep their order and remote id.
            remoteCategories.forEach { category ->
                val existing = catalog.findCategory(playlistId, kind, category.name)
                val id = existing?.id ?: catalog.insertCategory(
                    Category(
                        playlistId = playlistId,
                        remoteId = category.id,
                        name = category.name,
                        kind = kind,
                        sortIndex = categoryOrder++,
                    ),
                )
                idByRemoteCategory[category.id] = id
                idByName[category.name] = id
            }

            val incoming = ArrayList<Stream>(drafts.size)
            drafts.forEachIndexed { index, draft ->
                val categoryId = when {
                    draft.categoryRemoteId != null -> idByRemoteCategory[draft.categoryRemoteId]
                    draft.categoryName != null -> idByName[draft.categoryName] ?: run {
                        val name = draft.categoryName
                        val existing = catalog.findCategory(playlistId, kind, name)
                        val id = existing?.id ?: catalog.insertCategory(
                            Category(
                                playlistId = playlistId,
                                name = name,
                                kind = kind,
                                sortIndex = categoryOrder++,
                            ),
                        )
                        idByName[name] = id
                        id
                    }

                    else -> null
                }
                val existing = existingByUid[draft.uid]
                val stream = Stream(
                    id = existing?.id ?: 0,
                    playlistId = playlistId,
                    categoryId = categoryId,
                    kind = kind,
                    uid = draft.uid,
                    remoteId = draft.remoteId,
                    name = draft.name,
                    streamUrl = draft.url,
                    logoUrl = draft.logoUrl,
                    // A manual mapping wins over the one the provider ships.
                    epgKey = overrides[draft.uid]?.epgKey ?: draft.epgKey,
                    tvgName = draft.tvgName,
                    channelNumber = draft.channelNumber,
                    sortIndex = index,
                    catchupSource = draft.catchupSource,
                    catchupDays = draft.catchupDays,
                    catchupType = draft.catchupType,
                    isRadio = draft.isRadio,
                    // A refresh must not wipe what the user chose for this
                    // channel: the provider owns the stream, not these fields.
                    hidden = existing?.hidden ?: false,
                    customName = existing?.customName,
                    manualNumber = existing?.manualNumber,
                    tag = existing?.tag,
                    epgOffsetMinutes = existing?.epgOffsetMinutes ?: 0,
                    audioLanguage = existing?.audioLanguage,
                    subtitleLanguage = existing?.subtitleLanguage,
                    showOnTvHome = existing?.showOnTvHome ?: false,
                    customLogoPath = existing?.customLogoPath,
                    forceSoftwareDecoder = existing?.forceSoftwareDecoder ?: false,
                    subtitleUri = existing?.subtitleUri,
                )
                incoming += stream
            }

            // Only the rows the provider actually changed are written.
            val writes = planWrites(existingByUid, incoming)
            // SQLite caps the host variables of one statement (999 on old
            // Android), and a refresh can drop thousands of channels at once.
            writes.delete.toList().chunked(INSERT_CHUNK).forEach { chunk ->
                catalog.deleteStreamsByUid(playlistId, kind, chunk)
            }
            writes.update.chunked(INSERT_CHUNK).forEach { catalog.updateStreams(it) }
            writes.insert.chunked(INSERT_CHUNK).forEach { catalog.insertStreams(it) }
            // Categories that vanished from the provider and have no channels left.
            catalog.deleteEmptyCategories(playlistId)
            drafts.size
        }
    }

    /**
     * An empty answer for a kind that used to be full is a failure, not a
     * deletion: a transient `[]` would otherwise wipe the catalogue and report
     * success. The whole import is one transaction, so the other kinds roll
     * back with it and the stored rows stay.
     */
    private suspend fun emptyKind(playlist: Playlist, kind: StreamKind, previous: Int): Int {
        if (previous > 0) {
            throw IOException("The provider returned no ${kind.name.lowercase()} this time")
        }
        return clearKind(playlist.id, kind)
    }

    /**
     * A provider that deliberately lists zero entries of a kind still owns that
     * kind: its old rows go away without failing the import.
     */
    private suspend fun clearKind(playlistId: Long, kind: StreamKind): Int = db.withTransaction {
        db.catalogDao().deleteStreamsOfKind(playlistId, kind)
        db.catalogDao().deleteEmptyCategories(playlistId)
        0
    }

    private fun XtreamStreamInfo.toDraft(
        endpoint: XtreamEndpoint,
        extension: String,
    ): StreamDraft {
        val url = XtreamUrls.liveStreamUrl(endpoint, id, extension)
        // A panel that flags an archive but reports zero days cannot say how far
        // back it goes: offering one day invents an archive the viewer cannot use.
        val availableArchiveDays = catchupDaysOf(supportsArchive, archiveDays)
        val hasArchive = availableArchiveDays > 0
        return StreamDraft(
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
    private fun XtreamStreamInfo.toMovieDraft(endpoint: XtreamEndpoint) = StreamDraft(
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
    private fun XtreamStreamInfo.toSeriesDraft() = StreamDraft(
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

    private data class StreamDraft(
        val uid: String,
        val remoteId: String?,
        val name: String,
        val url: String,
        val logoUrl: String?,
        val epgKey: String?,
        val tvgName: String?,
        val channelNumber: Int?,
        val categoryRemoteId: String?,
        val categoryName: String?,
        val catchupSource: String? = null,
        val catchupDays: Int = 0,
        val catchupType: String? = null,
        val isRadio: Boolean = false,
    )

    private companion object {
        const val INSERT_CHUNK = 400
        const val UNCATEGORISED = "Uncategorised"
    }
}

/** Days of catch-up a panel really offers: a flag without a duration is none. */
internal fun catchupDaysOf(supportsArchive: Boolean, archiveDays: Int): Int =
    if (supportsArchive && archiveDays > 0) archiveDays else 0
