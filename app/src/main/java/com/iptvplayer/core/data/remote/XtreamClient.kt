package com.iptvplayer.core.data.remote

import com.iptvplayer.core.common.sanitizeImageUrl
import com.iptvplayer.core.data.model.StreamKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Client for the Xtream Codes API.
 *
 * Responses are parsed defensively through [JsonElement]: panels are wildly
 * inconsistent about types (numbers as strings, `"0"`/`0`/`false` for booleans,
 * sometimes a plain error string instead of JSON) and a strict deserialiser
 * breaks on all of it.
 */
@Singleton
class XtreamClient @Inject constructor(
    private val client: OkHttpClient,
) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        allowSpecialFloatingPointValues = true
    }

    suspend fun authenticate(endpoint: XtreamEndpoint): XtreamAccount {
        if (!endpoint.isComplete) throw XtreamException("Username and password are required")
        val root = apiCall(endpoint, action = null) as? JsonObject
            ?: throw XtreamException("Unexpected response from the server")
        val userInfo = root["user_info"] as? JsonObject
        val serverInfo = root["server_info"] as? JsonObject

        val status = userInfo?.string("status")
        val auth = userInfo?.string("auth")?.lowercase()
        val accepted = auth == "1" || auth == "true" ||
            status.equals("Active", ignoreCase = true) ||
            status.equals("Trial", ignoreCase = true)
        if (!accepted) {
            val message = userInfo?.string("message")
            throw XtreamException(
                message?.takeIf { it.isNotBlank() } ?: "The provider rejected these credentials",
            )
        }

        return XtreamAccount(
            username = userInfo?.string("username") ?: endpoint.username,
            status = status,
            isTrial = userInfo?.bool("is_trial") ?: false,
            expiresAtEpochSeconds = userInfo?.long("exp_date"),
            maxConnections = userInfo?.int("max_connections"),
            activeConnections = userInfo?.int("active_cons"),
            allowedOutputFormats = (userInfo?.get("allowed_output_formats") as? JsonArray)
                ?.mapNotNull { it.stringOrNull() }
                ?.filter { it.isNotBlank() }
                .orEmpty(),
            serverTimezone = serverInfo?.string("timezone"),
            serverProtocol = serverInfo?.string("server_protocol"),
        )
    }

    suspend fun categories(endpoint: XtreamEndpoint, kind: StreamKind): List<XtreamCategory> {
        val action = when (kind) {
            StreamKind.LIVE -> "get_live_categories"
            StreamKind.MOVIE -> "get_vod_categories"
            StreamKind.SERIES -> "get_series_categories"
        }
        return apiCall(endpoint, action).asObjectArray().mapNotNull { obj ->
            val id = obj.string("category_id") ?: return@mapNotNull null
            XtreamCategory(
                id = id,
                name = obj.string("category_name")?.ifBlank { null } ?: "Unnamed",
                parentId = obj.int("parent_id"),
            )
        }
    }

    suspend fun streams(
        endpoint: XtreamEndpoint,
        kind: StreamKind,
        categoryId: String? = null,
    ): List<XtreamStreamInfo> {
        val action = when (kind) {
            StreamKind.LIVE -> "get_live_streams"
            StreamKind.MOVIE -> "get_vod_streams"
            StreamKind.SERIES -> "get_series"
        }
        val extra = if (categoryId != null) mapOf("category_id" to categoryId) else emptyMap()
        return apiCall(endpoint, action, extra).asObjectArray().mapNotNull { obj ->
            val id = obj.string("stream_id")
                ?: obj.string("series_id")
                ?: obj.string("vod_id")
                ?: return@mapNotNull null
            val name = obj.string("name") ?: return@mapNotNull null
            XtreamStreamInfo(
                id = id,
                name = name,
                kind = kind,
                categoryId = obj.string("category_id"),
                iconUrl = sanitizeImageUrl(obj.string("stream_icon") ?: obj.string("cover")),
                epgChannelId = obj.string("epg_channel_id"),
                channelNumber = obj.int("num"),
                containerExtension = obj.string("container_extension"),
                supportsArchive = obj.bool("tv_archive"),
                directSource = obj.string("direct_source"),
            )
        }
    }

    /**
     * Episodes of one series, sorted by season then episode number.
     *
     * Panels describe the episode tree in several shapes: `episodes` is normally
     * an object keyed by season number, but some send an array of such objects
     * and others an empty array when nothing is published. Every shape degrades
     * to an empty list instead of throwing, so the UI can always render "no
     * episodes" without a special case.
     */
    suspend fun seriesInfo(endpoint: XtreamEndpoint, seriesId: String): List<XtreamEpisodeInfo> {
        val root = apiCall(
            endpoint,
            action = "get_series_info",
            extra = mapOf("series_id" to seriesId),
        ) as? JsonObject ?: return emptyList()

        val episodes = ArrayList<XtreamEpisodeInfo>()
        when (val seasons = root["episodes"]) {
            // The common shape: { "1": [ episode, ... ], "2": [ ... ] }.
            is JsonObject -> seasons.forEach { (key, season) ->
                episodes += season.parseSeason(key.toIntOrNull())
            }
            // Same objects, wrapped in an array.
            is JsonArray -> seasons.forEach { element ->
                (element as? JsonObject)?.forEach { (key, season) ->
                    episodes += season.parseSeason(key.toIntOrNull())
                }
            }
            else -> Unit
        }
        return episodes.sortedWith(compareBy({ it.season }, { it.episodeNumber }))
    }

    /**
     * Short EPG for one channel. Titles and descriptions come base64-encoded on
     * most panels, which is why they are decoded here.
     */
    suspend fun shortEpg(
        endpoint: XtreamEndpoint,
        streamId: String,
        limit: Int = 8,
    ): List<XtreamShortEpgEntry> {
        val root = apiCall(
            endpoint,
            action = "get_short_epg",
            extra = mapOf("stream_id" to streamId, "limit" to limit.toString()),
        ) as? JsonObject ?: return emptyList()
        return (root["epg_listings"] as? JsonArray).orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val title = obj.string("title")?.let(::decodeMaybeBase64) ?: return@mapNotNull null
            val start = obj.long("start_timestamp")?.times(1000)
                ?: XtreamTimes.parse(obj.string("start"))
            val end = obj.long("stop_timestamp")?.times(1000)
                ?: XtreamTimes.parse(obj.string("end"))
            if (start == null || end == null || end <= start) return@mapNotNull null
            XtreamShortEpgEntry(
                title = title,
                description = obj.string("description")?.let(::decodeMaybeBase64),
                startUtc = start,
                endUtc = end,
                channelId = obj.string("channel_id"),
            )
        }
    }

    /**
     * Reads one season's episode array. [keyedSeason] is the season number the
     * panel used as the JSON key, used when the episodes do not carry one.
     */
    private fun JsonElement.parseSeason(keyedSeason: Int?): List<XtreamEpisodeInfo> {
        val array = this as? JsonArray ?: return emptyList()
        return array.mapIndexedNotNull { index, element ->
            (element as? JsonObject)?.toEpisodeInfo(keyedSeason, index + 1)
        }
    }

    private fun JsonObject.toEpisodeInfo(keyedSeason: Int?, position: Int): XtreamEpisodeInfo? {
        // Without a provider id there is nothing to play, so the entry is dropped.
        val id = string("id") ?: return null
        val info = this["info"] as? JsonObject
        // `episode_num` is absent on some panels; the position inside the season
        // still gives the viewer a number and a usable fallback title.
        val number = int("episode_num") ?: int("episode_number") ?: position
        val title = string("title")?.let { decodeMaybeBase64(it) }?.takeIf { it.isNotBlank() }
            ?: "Episode $number"
        return XtreamEpisodeInfo(
            id = id,
            season = int("season") ?: int("season_number") ?: keyedSeason ?: 0,
            episodeNumber = number,
            title = title,
            containerExtension = string("container_extension") ?: DEFAULT_CONTAINER_EXTENSION,
            durationSeconds = parseDurationSeconds(info?.string("duration")),
            plot = info?.string("plot")?.let { decodeMaybeBase64(it) },
            iconUrl = sanitizeImageUrl(info?.string("movie_image")),
        )
    }

    /**
     * Xtream sends `info.duration` as `HH:MM:SS`, `MM:SS` or plain seconds.
     * Anything else (missing, empty, zero) is treated as unknown, leaving the
     * player to detect the real duration.
     */
    private fun parseDurationSeconds(raw: String?): Int? {
        val parts = raw?.trim()?.split(':') ?: return null
        if (parts.size > 3) return null
        var total = 0.0
        for (part in parts) {
            val value = part.trim().toDoubleOrNull() ?: return null
            total = total * 60 + value
        }
        return total.toInt().takeIf { it > 0 }
    }

    private suspend fun apiCall(
        endpoint: XtreamEndpoint,
        action: String?,
        extra: Map<String, String> = emptyMap(),
    ): JsonElement {
        val url = XtreamUrls.apiUrl(endpoint, action, extra)
        val body = withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url).get().build()
            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw XtreamException("The server answered HTTP ${response.code}")
                    }
                    response.body?.string().orEmpty()
                }
            } catch (e: XtreamException) {
                throw e
            } catch (e: IOException) {
                throw XtreamException(
                    "Could not reach ${endpoint.baseUrl}: ${e.message ?: "connection failed"}",
                    e,
                )
            } catch (e: IllegalArgumentException) {
                throw XtreamException("The server address is not valid: ${endpoint.baseUrl}", e)
            }
        }
        if (body.isBlank()) throw XtreamException("The server returned an empty response")
        return try {
            json.parseToJsonElement(body)
        } catch (e: Exception) {
            throw XtreamException("The server did not return a valid API response", e)
        }
    }

    private fun decodeMaybeBase64(value: String): String {
        if (value.isBlank()) return value
        // Titles are base64 on most panels, but not all of them: a plain title
        // made only of base64 characters is common ("Nested", "12345") and has
        // to come back untouched.
        val looksEncoded = !value.contains(' ') && value.length > 3 && value.matches(BASE64_PATTERN)
        if (!looksEncoded) return value
        return runCatching {
            val text = String(Base64.getDecoder().decode(value), Charsets.UTF_8).trim()
            // The decoder is happy to turn any alphabet-only string into bytes,
            // so the verdict is in the result: bytes that were never valid UTF-8
            // (or decode to control characters) mean this was not base64.
            val wasEncoded = text.none { it == '�' } &&
                text.none { c -> c.code in 1..8 || c.code in 14..31 }
            if (wasEncoded && text.isNotBlank()) text else value
        }.getOrDefault(value)
    }

    private companion object {
        val BASE64_PATTERN = Regex("^[A-Za-z0-9+/]+={0,2}$")

        /** Fallback when a panel omits `container_extension` on an episode. */
        const val DEFAULT_CONTAINER_EXTENSION = "mp4"
    }
}

private fun JsonElement?.stringOrNull(): String? =
    (this as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" }

private fun JsonObject.string(key: String): String? = this[key].stringOrNull()

private fun JsonObject.int(key: String): Int? = string(key)?.toDoubleOrNull()?.toInt()

private fun JsonObject.long(key: String): Long? = string(key)?.toDoubleOrNull()?.toLong()

private fun JsonObject.bool(key: String): Boolean =
    string(key)?.let { it == "1" || it.equals("true", ignoreCase = true) } ?: false

private fun JsonElement?.asObjectArray(): List<JsonObject> =
    (this as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

/** Parses the `yyyy-MM-dd HH:mm:ss` timestamps Xtream uses when no epoch is sent. */
internal object XtreamTimes {
    fun parse(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        val parts = value.trim().split(' ', 'T')
        val date = parts.getOrNull(0)?.split('-') ?: return null
        if (date.size < 3) return null
        val time = parts.getOrNull(1)?.split(':')
        return runCatching {
            LocalDateTime.of(
                date[0].toInt(),
                date[1].toInt(),
                date[2].toInt(),
                time?.getOrNull(0)?.toInt() ?: 0,
                time?.getOrNull(1)?.toInt() ?: 0,
                time?.getOrNull(2)?.toInt() ?: 0,
            ).toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrNull()
    }
}
