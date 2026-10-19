package com.iptvplayer.core.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
 *
 * Provider failures are raised as [XtreamException], the same error type the
 * Xtream client uses, so the importer records a readable message instead of
 * silently treating a dead portal as "zero channels".
 */
@Singleton
class StalkerClient @Inject constructor(
    private val client: OkHttpClient,
) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Authenticates and returns the session token. */
    suspend fun handshake(portalUrl: String, mac: String): String {
        val url = portalUrl(portalUrl) + "/portal.php?action=handshake&mac=${mac.trim()}"
        val body = fetch { url(url) }
        val js = parseJs(body)
        // A wrong or unknown MAC answers HTTP 200 with no token in `js`.
        return js.string("token") ?: throw XtreamException("The portal rejected this MAC address")
    }

    /**
     * Live channels, optionally filtered by genre.
     *
     * The list endpoint is paginated: `js.max_page` counts the pages and each
     * page is one request. Portals that omit the pagination fields get the old
     * single-page behaviour, and [MAX_PAGES] keeps a miscounting portal from
     * looping forever. Transport, status and shape errors are raised, never
     * swallowed into an empty list.
     */
    suspend fun liveChannels(portalUrl: String, token: String?, mac: String): List<StalkerStream> {
        val base = portalUrl(portalUrl)
        val channels = ArrayList<StalkerStream>()
        val seen = HashSet<String>()
        withContext(Dispatchers.IO) {
            var page = 1
            // Single page until the portal says otherwise.
            var maxPage = 1
            while (page <= maxPage && page <= MAX_PAGES) {
                val url = "$base/portal.php?action=get_ordered_list&type=itv&genre=*&p=$page"
                val body = fetch {
                    url(url)
                    token?.let { header("Authorization", "Bearer $it") }
                    header("Cookie", "mac=$mac; stb_lang=en; timezone=Europe/Madrid")
                    header("X-User-Agent", "Model: MAG250; Link: Ethernet")
                }
                val js = parseJs(body)
                if (page == 1) {
                    js.int("max_page")?.coerceIn(1, MAX_PAGES)?.let { maxPage = it }
                }
                val items = (js["data"] as? JsonArray ?: js["items"] as? JsonArray)
                    ?: throw XtreamException("The portal did not return a channel list")
                var addedAny = false
                for (element in items) {
                    val obj = element as? JsonObject ?: continue
                    val id = obj.string("id") ?: continue
                    val name = obj.string("name") ?: continue
                    // Some portals overlap or repeat pages; the id is the dedupe key.
                    if (!seen.add(id)) continue
                    channels += StalkerStream(id = id, name = name, cmd = obj.string("cmd").orEmpty())
                    addedAny = true
                }
                page++
                if (items.isEmpty() || !addedAny) break
            }
        }
        return channels
    }

    data class StalkerStream(val id: String, val name: String, val cmd: String)

    private fun portalUrl(portalUrl: String) = portalUrl.trimEnd('/')

    /**
     * Mirrors [XtreamClient]'s error handling so both providers fail the same
     * way, including readable messages for transport and address problems.
     */
    private suspend fun fetch(configure: Request.Builder.() -> Unit): String =
        withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder().apply(configure).get().build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw XtreamException("The server answered HTTP ${response.code}")
                    }
                    response.body?.string().orEmpty()
                }
            } catch (e: XtreamException) {
                throw e
            } catch (e: IOException) {
                throw XtreamException("Could not reach the portal: ${e.message ?: "connection failed"}", e)
            } catch (e: IllegalArgumentException) {
                throw XtreamException("The portal address is not valid", e)
            }
        }

    private fun parseJs(body: String): JsonObject {
        if (body.isBlank()) throw XtreamException("The portal returned an empty response")
        val root = try {
            json.parseToJsonElement(body)
        } catch (e: Exception) {
            throw XtreamException("The portal did not return a valid response", e)
        }
        return (root as? JsonObject)?.get("js") as? JsonObject
            ?: throw XtreamException("Unexpected response from the portal")
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.content?.takeIf { it != "null" && it.isNotBlank() }

    private fun JsonObject.int(key: String): Int? = string(key)?.toDoubleOrNull()?.toInt()

    private companion object {
        /** Hard cap on list pages so a broken portal cannot loop forever. */
        const val MAX_PAGES = 100
    }
}
