package com.iptvplayer.core.data.repo

import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.ArtworkCache
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.remote.TmdbClient
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Series posters from TMDB, cached by the stable catalogue identity.
 *
 * The provider's series covers point at an internal Plex that is unreachable
 * from the viewer's network; TMDB returns a poster by title. The cache stops a
 * scroll from asking twice for the same series and survives playlist refreshes.
 */
@Singleton
class ArtworkRepository @Inject constructor(
    private val db: AppDatabase,
    private val tmdb: TmdbClient,
) {

    /** Cached posters for [streams], keyed by stream id. */
    suspend fun cached(streams: List<Stream>): Map<Long, String> {
        if (streams.isEmpty()) return emptyMap()
        val byPlaylist = streams.groupBy { it.playlistId }
        val result = HashMap<Long, String>(streams.size)
        for ((playlistId, list) in byPlaylist) {
            val rows = db.artworkCacheDao().forUids(playlistId, list.map { it.uid })
            if (rows.isEmpty()) continue
            val byUid = rows.associateBy { it.uid }
            list.forEach { stream ->
                byUid[stream.uid]?.let { result[stream.id] = it.posterUrl }
            }
        }
        return result
    }

    /** Resolves and caches one poster, or null when TMDB has nothing. */
    suspend fun resolve(stream: Stream, apiKey: String): String? {
        val poster = tmdb.posterFor(
            kind = stream.kind,
            rawTitle = stream.displayName,
            apiKey = apiKey,
            language = Locale.getDefault().toLanguageTag(),
        ) ?: return null
        db.artworkCacheDao().upsert(
            ArtworkCache(
                playlistId = stream.playlistId,
                uid = stream.uid,
                posterUrl = poster,
            ),
        )
        return poster
    }
}
