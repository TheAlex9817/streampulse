package com.iptvplayer.core.data.parser

import com.iptvplayer.core.common.panelInt
import com.iptvplayer.core.data.model.StreamKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.InputStream

/**
 * Reads the OTC format, OTT Navigator's own JSON channel list.
 *
 * Shape: `provider` (guide, archive defaults), `categories` (id to name) and
 * `channels` (name, url, category id, number, icon, epg id, archive). Unknown
 * fields are ignored; a channel without a name or URL is dropped.
 */
object OtcJsonParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(input: InputStream, onEntry: (M3uEntry) -> Unit): M3uHeader {
        val root = runCatching {
            json.parseToJsonElement(input.reader().readText()) as? JsonObject
        }.getOrNull() ?: return M3uHeader()

        val provider = root["provider"] as? JsonObject
        val epgUrls = provider?.get("epg")?.stringList().orEmpty()
        val defaultArchiveDays = provider?.int("archive_days") ?: 0
        val defaultArchiveSource = provider?.string("archive_source")
        val defaultArchiveType = provider?.string("archive_type")

        val categories = (root["categories"] as? JsonObject).orEmpty().mapValues { (id, value) ->
            (value as? JsonObject)?.string("name")?.takeIf { it.isNotBlank() } ?: id
        }

        val channels = root["channels"] as? JsonArray ?: return M3uHeader(epgUrls = epgUrls)
        for (element in channels) {
            val obj = element as? JsonObject ?: continue
            val url = obj.string("url")?.takeIf { it.isNotBlank() } ?: continue
            val name = obj.string("name")?.takeIf { it.isNotBlank() } ?: nameFromStreamUrl(url)
            onEntry(
                M3uEntry(
                    name = name,
                    url = url,
                    kind = when (obj.string("type")?.lowercase()) {
                        "movie" -> StreamKind.MOVIE
                        "series" -> StreamKind.SERIES
                        else -> StreamKind.LIVE
                    },
                    group = obj.string("category")?.let { categories[it] }
                        ?: if (obj.string("type")?.lowercase() == "radio") "Radio" else null,
                    tvgId = obj.string("epg_id"),
                    logoUrl = obj.string("icon"),
                    channelNumber = obj.int("number"),
                    userAgent = obj.string("user_agent"),
                    referrer = obj.string("referrer"),
                    catchupSource = obj.string("archive_source") ?: defaultArchiveSource,
                    catchupDays = obj.int("archive_days") ?: defaultArchiveDays,
                    catchupType = obj.string("archive_type") ?: defaultArchiveType,
                ),
            )
        }
        return M3uHeader(epgUrls = epgUrls)
    }

    private fun JsonElement.stringList(): List<String> = when (this) {
        is JsonArray -> mapNotNull { (it as? JsonPrimitive)?.content }
        is JsonPrimitive -> content.split(';')
        else -> emptyList()
    }.map { it.trim() }.filter { it.isNotEmpty() }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" }

    private fun JsonObject.int(key: String): Int? = panelInt(string(key))
}
