package com.iptvplayer.core.data.repo

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.iptvplayer.core.data.model.RadioStation
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Outcome of adding, editing or removing a station. */
sealed interface RadioCatalogResult {
    data class Success(val station: RadioStation) : RadioCatalogResult
    data class Rejected(val reason: Reason) : RadioCatalogResult

    enum class Reason {
        BLANK_NAME,
        INVALID_URL,
        DUPLICATE_URL,
        BUILTIN_PROTECTED,
        NOT_FOUND,
    }
}

/**
 * The radio station catalog: the bundled official stations plus the ones the
 * user adds.
 *
 * The bundled list is read from an asset and never written back. User changes
 * live in the app's DataStore as a single JSON value, so they survive
 * restarts: added stations, overrides of a bundled station and tombstones for
 * removed bundled ones. The same DataStore conventions as the rest of the app
 * apply, no database table is needed for a list this small.
 */
@Singleton
class RadioStationRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    @ApplicationContext private val context: Context,
) {

    /** The whole catalog: bundled stations (with their overrides) then user ones. */
    val stations: Flow<List<RadioStation>> = flow {
        val builtins = builtins()
        emitAll(dataStore.data.map { prefs -> resolve(builtins, decode(prefs[KEY_CATALOG])) })
    }

    /** Reads the catalog once, for callers that are not collecting a flow. */
    suspend fun catalog(): List<RadioStation> = stations.first()

    suspend fun add(name: String, streamUrl: String): RadioCatalogResult {
        val catalog = catalog()
        validate(name, streamUrl, catalog, editingId = null)?.let { return RadioCatalogResult.Rejected(it) }
        val station = RadioStation(
            id = "user-${UUID.randomUUID()}",
            name = name.trim(),
            streamUrl = streamUrl.trim(),
            builtin = false,
        )
        update { it.copy(user = it.user + station) }
        return RadioCatalogResult.Success(station)
    }

    /**
     * Renames a station or changes its stream.
     *
     * Bundled stations are protected: [allowBuiltin] is the explicit rule that
     * lets the caller override one, and the change is kept as a user override
     * instead of touching the asset.
     */
    suspend fun edit(
        id: String,
        name: String,
        streamUrl: String,
        allowBuiltin: Boolean = false,
    ): RadioCatalogResult {
        val catalog = catalog()
        val target = catalog.firstOrNull { it.id == id }
            ?: return RadioCatalogResult.Rejected(RadioCatalogResult.Reason.NOT_FOUND)
        if (target.builtin && !allowBuiltin) {
            return RadioCatalogResult.Rejected(RadioCatalogResult.Reason.BUILTIN_PROTECTED)
        }
        validate(name, streamUrl, catalog, editingId = id)?.let { return RadioCatalogResult.Rejected(it) }
        val updated = target.copy(name = name.trim(), streamUrl = streamUrl.trim())
        update { stored ->
            if (target.builtin) {
                stored.copy(builtinOverrides = stored.builtinOverrides + (id to updated))
            } else {
                stored.copy(user = stored.user.map { if (it.id == id) updated else it })
            }
        }
        return RadioCatalogResult.Success(updated)
    }

    /**
     * Removes a station. A bundled station needs [allowBuiltin] and is then
     * hidden with a tombstone rather than deleted from the asset.
     */
    suspend fun remove(id: String, allowBuiltin: Boolean = false): RadioCatalogResult {
        val target = catalog().firstOrNull { it.id == id }
            ?: return RadioCatalogResult.Rejected(RadioCatalogResult.Reason.NOT_FOUND)
        if (target.builtin && !allowBuiltin) {
            return RadioCatalogResult.Rejected(RadioCatalogResult.Reason.BUILTIN_PROTECTED)
        }
        update { stored ->
            stored.copy(
                user = stored.user.filterNot { it.id == id },
                builtinOverrides = stored.builtinOverrides - id,
                removedBuiltins = if (target.builtin) stored.removedBuiltins + id else stored.removedBuiltins,
            )
        }
        return RadioCatalogResult.Success(target)
    }

    private fun validate(
        name: String,
        streamUrl: String,
        catalog: List<RadioStation>,
        editingId: String?,
    ): RadioCatalogResult.Reason? {
        if (name.isBlank()) return RadioCatalogResult.Reason.BLANK_NAME
        val url = streamUrl.trim()
        if (!isValidStreamUrl(url)) return RadioCatalogResult.Reason.INVALID_URL
        if (catalog.any { it.id != editingId && it.streamUrl == url }) {
            return RadioCatalogResult.Reason.DUPLICATE_URL
        }
        return null
    }

    /** An http(s) URL with a host, the same rule the rest of the app applies. */
    private fun isValidStreamUrl(raw: String): Boolean {
        val url = raw.toHttpUrlOrNull() ?: return false
        return url.scheme == "http" || url.scheme == "https"
    }

    private suspend fun builtins(): List<RadioStation> {
        cachedBuiltins?.let { return it }
        return withContext(Dispatchers.IO) {
            val parsed = context.applicationContext.assets.open(ASSET).bufferedReader().use { reader ->
                json.decodeFromString<List<RadioStation>>(reader.readText())
            }
            cachedBuiltins = parsed
            parsed
        }
    }

    private fun resolve(builtins: List<RadioStation>, stored: StoredCatalog): List<RadioStation> {
        val bundled = builtins
            .filterNot { it.id in stored.removedBuiltins }
            .map { stored.builtinOverrides[it.id] ?: it }
        return bundled + stored.user
    }

    private suspend fun update(block: (StoredCatalog) -> StoredCatalog) {
        dataStore.edit { prefs ->
            prefs[KEY_CATALOG] = json.encodeToString(block(decode(prefs[KEY_CATALOG])))
        }
    }

    private fun decode(raw: String?): StoredCatalog {
        if (raw.isNullOrBlank()) return StoredCatalog()
        return runCatching { json.decodeFromString<StoredCatalog>(raw) }.getOrDefault(StoredCatalog())
    }

    /**
     * Everything the user changed, in one value. Overrides keep the id of the
     * bundled station they replace and tombstones keep the id of the removed
     * one, so the bundled asset stays the source of truth for the rest.
     */
    @Serializable
    private data class StoredCatalog(
        val user: List<RadioStation> = emptyList(),
        val builtinOverrides: Map<String, RadioStation> = emptyMap(),
        val removedBuiltins: Set<String> = emptySet(),
    )

    private companion object {
        const val ASSET = "radio_stations.json"
        val KEY_CATALOG = stringPreferencesKey("radio_station_catalog")
        val json = Json { ignoreUnknownKeys = true }

        @Volatile
        var cachedBuiltins: List<RadioStation>? = null
    }
}
