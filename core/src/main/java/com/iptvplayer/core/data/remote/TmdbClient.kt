package com.iptvplayer.core.data.remote

import com.iptvplayer.core.common.TmdbCandidate
import com.iptvplayer.core.common.TmdbQuery
import com.iptvplayer.core.data.model.StreamKind
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * TMDB artwork lookup. The key belongs to the viewer: it is entered in
 * Settings, stored like any other preference and never shipped with the app.
 *
 * Only the poster path is used; titles and ratings stay the provider's.
 */
@Singleton
class TmdbClient @Inject constructor(
    private val client: OkHttpClient,
) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun posterFor(
        kind: StreamKind,
        rawTitle: String,
        apiKey: String,
        language: String = Locale.getDefault().toLanguageTag(),
    ): String? = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext null
        val query = TmdbQuery.clean(rawTitle)
        if (query.isEmpty()) return@withContext null
        val year = TmdbQuery.year(rawTitle)
        val path = if (kind == StreamKind.MOVIE) "search/movie" else "search/tv"
        val url = "https://api.themoviedb.org/3/$path".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("api_key", apiKey)
            ?.addQueryParameter("language", language)
            ?.addQueryParameter("include_adult", "false")
            ?.addQueryParameter("query", query)
            ?.apply {
                if (year != null) {
                    addQueryParameter(
                        if (kind == StreamKind.MOVIE) "year" else "first_air_date_year",
                        year.toString(),
                    )
                }
            }
            ?.build()
            ?: return@withContext null
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()
        runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val root = json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                val results = root["results"]?.jsonArray ?: return@use null
                val candidates = results.mapNotNull { element ->
                    val obj = element as? JsonObject ?: return@mapNotNull null
                    val title = obj["name"]?.jsonPrimitive?.contentOrNull
                        ?: obj["title"]?.jsonPrimitive?.contentOrNull
                        ?: return@mapNotNull null
                    val date = obj["first_air_date"]?.jsonPrimitive?.contentOrNull
                        ?: obj["release_date"]?.jsonPrimitive?.contentOrNull
                    TmdbCandidate(
                        title = title,
                        year = date?.take(4)?.toIntOrNull(),
                        posterPath = obj["poster_path"]?.jsonPrimitive?.contentOrNull,
                    )
                }
                TmdbQuery.bestPoster(candidates, query, year)?.let(TmdbQuery::posterUrl)
            }
        }.getOrNull()
    }
}
