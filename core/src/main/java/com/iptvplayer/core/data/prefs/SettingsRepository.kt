package com.iptvplayer.core.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {

    val settings: Flow<AppSettings> = dataStore.data.map { prefs ->
        AppSettings(
            themeMode = prefs[KEY_THEME_MODE].toThemeMode(),
            useHardwareDecoding = prefs[KEY_HARDWARE_DECODING] ?: true,
            lowLatencyMode = prefs[KEY_LOW_LATENCY] ?: false,
            matchDisplayFrameRate = prefs[KEY_MATCH_FRAME_RATE] ?: true,
            trustUnknownCertificates = prefs[KEY_TRUST_CERTS] ?: false,
            bufferSizeMs = (prefs[KEY_BUFFER_SIZE] ?: DEFAULT_BUFFER_MS).coerceIn(500, 10_000),
            userAgent = prefs[KEY_USER_AGENT].orEmpty(),
            outputFormat = prefs[KEY_OUTPUT_FORMAT].toOutputFormat(),
            autoRefreshEnabled = prefs[KEY_AUTO_REFRESH] ?: true,
            syncOnWifiOnly = prefs[KEY_SYNC_WIFI_ONLY] ?: false,
            refreshIntervalHours = (prefs[KEY_REFRESH_HOURS] ?: 6).coerceIn(1, 168),
            epgSyncEnabled = prefs[KEY_EPG_SYNC] ?: true,
            epgDaysToKeep = (prefs[KEY_EPG_DAYS] ?: 3).coerceIn(1, 14),
            keepEpgHistoryHours = (prefs[KEY_EPG_HISTORY] ?: 12).coerceIn(0, 48),
            preferredAudioLanguage = prefs[KEY_AUDIO_LANGUAGE].orEmpty(),
            lastPlaylistId = prefs[KEY_LAST_PLAYLIST]?.takeIf { it > 0 },
            activeProfileId = prefs[KEY_ACTIVE_PROFILE]?.takeIf { it > 0 },
            parentalPin = prefs[KEY_PARENTAL_PIN]?.takeIf { it.isNotBlank() },
            multiviewLayout = prefs[KEY_MULTIVIEW_LAYOUT] ?: "2x2",
            multiviewChannels = prefs[KEY_MULTIVIEW_CHANNELS].orEmpty(),
            floatingSdCap = prefs[KEY_FLOATING_SD_CAP] ?: false,
        )
    }

    suspend fun setThemeMode(value: ThemeMode) = put(KEY_THEME_MODE, value.name)

    suspend fun setHardwareDecoding(value: Boolean) = put(KEY_HARDWARE_DECODING, value)

    suspend fun setLowLatencyMode(value: Boolean) = put(KEY_LOW_LATENCY, value)

    suspend fun setMatchDisplayFrameRate(value: Boolean) = put(KEY_MATCH_FRAME_RATE, value)

    suspend fun setTrustUnknownCertificates(value: Boolean) = put(KEY_TRUST_CERTS, value)

    suspend fun setBufferSize(ms: Int) = put(KEY_BUFFER_SIZE, ms.coerceIn(500, 10_000))

    suspend fun setUserAgent(value: String) = put(KEY_USER_AGENT, value.trim())

    suspend fun setOutputFormat(value: OutputFormat) = put(KEY_OUTPUT_FORMAT, value.name)

    suspend fun setAutoRefresh(value: Boolean) = put(KEY_AUTO_REFRESH, value)

    suspend fun setSyncOnWifiOnly(value: Boolean) = put(KEY_SYNC_WIFI_ONLY, value)

    suspend fun setRefreshIntervalHours(value: Int) = put(KEY_REFRESH_HOURS, value.coerceIn(1, 168))

    suspend fun setEpgSync(value: Boolean) = put(KEY_EPG_SYNC, value)

    suspend fun setEpgDaysToKeep(value: Int) = put(KEY_EPG_DAYS, value.coerceIn(1, 14))

    suspend fun setKeepEpgHistoryHours(value: Int) = put(KEY_EPG_HISTORY, value.coerceIn(0, 48))

    suspend fun setPreferredAudioLanguage(value: String) = put(KEY_AUDIO_LANGUAGE, value.trim())

    suspend fun setLastPlaylist(id: Long?) = put(KEY_LAST_PLAYLIST, id ?: 0L)

    suspend fun setActiveProfile(id: Long?) = put(KEY_ACTIVE_PROFILE, id ?: 0L)

    suspend fun setParentalPin(pin: String?) = put(KEY_PARENTAL_PIN, pin.orEmpty())

    suspend fun setMultiviewLayout(id: String) = put(KEY_MULTIVIEW_LAYOUT, id)

    suspend fun setMultiviewChannels(ids: String) = put(KEY_MULTIVIEW_CHANNELS, ids)

    suspend fun setFloatingSdCap(value: Boolean) = put(KEY_FLOATING_SD_CAP, value)

    private suspend fun <T> put(key: Preferences.Key<T>, value: T) {
        dataStore.edit { it[key] = value }
    }

    private fun String?.toThemeMode(): ThemeMode =
        ThemeMode.entries.firstOrNull { it.name == this } ?: ThemeMode.Dark

    private fun String?.toOutputFormat(): OutputFormat =
        OutputFormat.entries.firstOrNull { it.name == this } ?: OutputFormat.TS

    companion object {
        const val DEFAULT_BUFFER_MS = 1500

        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_HARDWARE_DECODING = booleanPreferencesKey("hardware_decoding")
        private val KEY_LOW_LATENCY = booleanPreferencesKey("low_latency_mode")
        private val KEY_MATCH_FRAME_RATE = booleanPreferencesKey("match_display_frame_rate")
        private val KEY_TRUST_CERTS = booleanPreferencesKey("trust_unknown_certificates")
        private val KEY_BUFFER_SIZE = intPreferencesKey("buffer_size_ms")
        private val KEY_USER_AGENT = stringPreferencesKey("user_agent")
        private val KEY_OUTPUT_FORMAT = stringPreferencesKey("output_format")
        private val KEY_AUTO_REFRESH = booleanPreferencesKey("auto_refresh")
        private val KEY_SYNC_WIFI_ONLY = booleanPreferencesKey("sync_wifi_only")
        private val KEY_REFRESH_HOURS = intPreferencesKey("refresh_interval_hours")
        private val KEY_EPG_SYNC = booleanPreferencesKey("epg_sync")
        private val KEY_EPG_DAYS = intPreferencesKey("epg_days_to_keep")
        private val KEY_EPG_HISTORY = intPreferencesKey("keep_epg_history_hours")
        private val KEY_AUDIO_LANGUAGE = stringPreferencesKey("audio_language")
        private val KEY_LAST_PLAYLIST = longPreferencesKey("last_playlist_id")
        private val KEY_ACTIVE_PROFILE = longPreferencesKey("active_profile_id")
        private val KEY_PARENTAL_PIN = stringPreferencesKey("parental_pin")
        private val KEY_MULTIVIEW_LAYOUT = stringPreferencesKey("multiview_layout")
        private val KEY_MULTIVIEW_CHANNELS = stringPreferencesKey("multiview_channels")
        private val KEY_FLOATING_SD_CAP = booleanPreferencesKey("floating_sd_cap")
    }
}
