package com.iptvplayer.core.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Client for a Stalker / Ministra / MAG portal.
 *
 * Stalker portals authenticate with a MAC address instead of a username and
 * password, and expose a single `portal.php` endpoint with an `action` query
 * parameter. Responses are JSON wrapped in a `{ "js": ... }` envelope.
 *
 * Only live (itv) channels are imported for now; VOD and series use the same
 * shape but need their own screens, which are tracked separately.
 */
@Singleton
class StalkerClient @Inject constructor(
    private val client: OkHttpClient,
) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Authenticates and returns the session token, or null on failure. */
    suspend fun handshake(portalUrl: String, mac: String): String? = withContext(Dispatchers.IO) {
        val url = "${portalUrl.trimEnd('/')}/portal.php?action=handshake&mac=${mac.trim()}"
        val request = Request.Builder().url(url).get().build()
        runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string().orEmpty()
                val root = json.parseToJsonElement(body).jsonObject
                root["js"]?.jsonObject?.get("token")?.jsonPrimitive?.content
            }
        }.getOrNull()
    }

    /** Live channels, optionally filtered by genre. */
    suspend fun liveChannels(portalUrl: String, token: String?, mac: String): List<StalkerStream> =
        withContext(Dispatchers.IO) {
            val url = buildString {
                append(portalUrl.trimEnd('/'))
                append("/portal.php?action=get_ordered_list&type=itv&genre=*")
                append("&p=1")
            }
            val request = Request.Builder().url(url).apply {
                token?.let { header("Authorization", "Bearer $it") }
                header("Cookie", "mac=$mac; stb_lang=en; timezone=Europe/Madrid")
                header("X-User-Agent", "Model: MAG250; Link: Ethernet")
            }.build()
            runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use emptyList()
                    val body = response.body?.string().orEmpty()
                    val root = json.parseToJsonElement(body).jsonObject
                    val items = root["js"]?.jsonObject?.get("data")?.jsonArray
                        ?: root["js"]?.jsonObject?.get("items")?.jsonArray
                        ?: return@use emptyList()
                    items.mapNotNull { el ->
                        val obj = el as? JsonObject ?: return@mapNotNull null
                        val id = obj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                        val name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                        val cmd = obj["cmd"]?.jsonPrimitive?.content ?: ""
                        StalkerStream(id = id, name = name, cmd = cmd)
                    }
                }
            }.getOrDefault(emptyList())
        }

    data class StalkerStream(val id: String, val name: String, val cmd: String)
}
