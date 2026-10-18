package com.iptvplayer.core.data.repo

import androidx.room.withTransaction
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.Episode
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.remote.XtreamClient
import com.iptvplayer.core.data.remote.XtreamUrls
import kotlinx.coroutines.flow.Flow
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Outcome of caching the episode list of one series. */
sealed interface EpisodeSyncResult {
    data class Imported(val count: Int) : EpisodeSyncResult

    /** M3U series: the row itself is playable, there is no episode list to fetch. */
    data object NotApplicable : EpisodeSyncResult

    data class Failed(val message: String) : EpisodeSyncResult
}

/**
 * Episodes of series, cached in the database.
 *
 * The episode tree is not part of the playlist import: Xtream publishes it per
 * series (`get_series_info`), and calling it for every series of a 5k-series
 * playlist would turn one import into thousands of requests. It is fetched the
 * first time the user opens a series and kept until the next sync.
 */
@Singleton
class SeriesRepository @Inject constructor(
    private val db: AppDatabase,
    private val xtreamClient: XtreamClient,
) {

    fun episodes(seriesStreamId: Long): Flow<List<Episode>> =
        db.catalogDao().observeEpisodes(seriesStreamId)

    suspend fun episode(id: Long): Episode? = db.catalogDao().episodeById(id)

    suspend fun hasEpisodes(seriesStreamId: Long): Boolean =
        db.catalogDao().countEpisodesOfStream(seriesStreamId) > 0

    /**
     * Fetches the episode list from the provider and caches it in the database.
     * Xtream only: episodes come from `get_series_info` per series, which is why
     * they are loaded on demand instead of at playlist import time.
     */
    suspend fun sync(stream: Stream): EpisodeSyncResult {
        val playlist = db.playlistDao().byId(stream.playlistId)
            ?: return EpisodeSyncResult.Failed("Playlist not found")
        if (playlist.type != PlaylistType.XTREAM) return EpisodeSyncResult.NotApplicable

        val endpoint = XtreamUrls.normalise(playlist.url, playlist.username, playlist.password)
            ?: return EpisodeSyncResult.Failed("The server address is not valid")
        val seriesId = stream.remoteId?.takeIf { it.isNotBlank() }
            ?: return EpisodeSyncResult.Failed("This series has no provider id")

        return try {
            val rows = xtreamClient.seriesInfo(endpoint, seriesId).map { episode ->
                Episode(
                    playlistId = playlist.id,
                    streamId = stream.id,
                    season = episode.season,
                    episodeNumber = episode.episodeNumber,
                    remoteId = episode.id,
                    title = episode.title,
                    streamUrl = XtreamUrls.seriesStreamUrl(
                        endpoint = endpoint,
                        episodeId = episode.id,
                        extension = episode.containerExtension,
                    ),
                    durationSeconds = episode.durationSeconds,
                    plot = episode.plot,
                    logoUrl = episode.iconUrl,
                )
            }
            // Replace the cached list atomically: the screen never sees a
            // half-deleted tree while the new one is being written.
            db.withTransaction {
                val catalog = db.catalogDao()
                catalog.deleteEpisodesOfStream(stream.id)
                rows.chunked(INSERT_CHUNK).forEach { catalog.insertEpisodes(it) }
            }
            EpisodeSyncResult.Imported(rows.size)
        } catch (e: IOException) {
            // XtreamException is an IOException too. A broken panel must reach
            // the UI as a message, never as a crash.
            EpisodeSyncResult.Failed(
                e.message?.takeIf { it.isNotBlank() } ?: "Could not load the episodes",
            )
        }
    }

    private companion object {
        const val INSERT_CHUNK = 200
    }
}
