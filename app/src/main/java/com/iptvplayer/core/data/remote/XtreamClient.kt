package com.iptvplayer.core.data.remote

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
                iconUrl = obj.string("stream_icon") ?: obj.string("cover"),
                epgChannelId = obj.string("epg_channel_id"),
                channelNumber = obj.int("num"),
                containerExtension = obj.string("container_extension"),
                supportsArchive = obj.bool("tv_archive"),
                directSource = obj.string("direct_source"),
            )
        }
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
        // Titles are base64 on most panels, but not on all of them.
        val looksEncoded = !value.contains(' ') && value.length > 3 && value.matches(BASE64_PATTERN)
        if (!looksEncoded) return value
        return runCatching {
            val decoded = String(Base64.getDecoder().decode(value), Charsets.UTF_8).trim()
            decoded.takeIf { it.isNotEmpty() && it.none { c -> c.code in 1..8 || c.code in 14..31 } } ?: value
        }.getOrDefault(value)
    }

    private companion object {
        val BASE64_PATTERN = Regex("^[A-Za-z0-9+/]+={0,2}$")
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
