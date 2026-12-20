package com.iptvplayer.core.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.iptvplayer.core.common.enumOrDefault
import com.iptvplayer.core.common.RecordingStorage
import com.iptvplayer.core.common.ScreenBrightness
import com.iptvplayer.core.common.SubtitleColor
import com.iptvplayer.core.common.SubtitleEdge
import com.iptvplayer.core.player.radio.RadioDelayProcessor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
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
            tmdbApiKey = prefs[KEY_TMDB_KEY].orEmpty(),
            remoteControlEnabled = prefs[KEY_REMOTE_CONTROL] ?: false,
            remoteControlPin = prefs[KEY_REMOTE_PIN].orEmpty(),
            remoteControlDeviceId = prefs[KEY_REMOTE_DEVICE_ID].orEmpty(),
            primaryAccent = enumOrDefault(prefs[KEY_PRIMARY_ACCENT], AccentColor.Emerald),
            secondaryAccent = enumOrDefault(prefs[KEY_SECONDARY_ACCENT], AccentColor.Amber),
            useHardwareDecoding = prefs[KEY_HARDWARE_DECODING] ?: true,
            lowLatencyMode = prefs[KEY_LOW_LATENCY] ?: false,
            matchDisplayFrameRate = prefs[KEY_MATCH_FRAME_RATE] ?: true,
            trustUnknownCertificates = prefs[KEY_TRUST_CERTS] ?: false,
            bufferSizeMs = (prefs[KEY_BUFFER_SIZE] ?: DEFAULT_BUFFER_MS).coerceIn(500, 10_000),
            liveRewindMb = (prefs[KEY_LIVE_REWIND_MB] ?: DEFAULT_LIVE_REWIND_MB).coerceIn(0, 512),
            // Same default as AppSettings: the proxy is off unless turned on.
            timeshiftEnabled = prefs[KEY_TIMESHIFT] ?: false,
            timeshiftStorage = prefs[KEY_TIMESHIFT_STORAGE].toTimeshiftStorage(),
            timeshiftMb = (prefs[KEY_TIMESHIFT_MB] ?: DEFAULT_TIMESHIFT_MB).coerceIn(32, 4_096),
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
            subtitlesEnabled = prefs[KEY_SUBTITLES] ?: false,
            subtitleTextScale = (prefs[KEY_SUBTITLE_SCALE] ?: 1f).coerceIn(0.6f, 1.6f),
            subtitleColor = enumOrDefault(prefs[KEY_SUBTITLE_COLOR], SubtitleColor.White),
            subtitleEdge = enumOrDefault(prefs[KEY_SUBTITLE_EDGE], SubtitleEdge.Outline),
            screenBrightness = enumOrDefault(prefs[KEY_SCREEN_BRIGHTNESS], ScreenBrightness.System),
            nightMode = prefs[KEY_NIGHT_MODE] ?: false,
            guideTextScale = prefs[KEY_GUIDE_TEXT_SCALE] ?: 1f,
            lockSettings = prefs[KEY_LOCK_SETTINGS] ?: false,
            resumeLastChannel = prefs[KEY_RESUME_LAST] ?: false,
            lastChannelId = prefs[KEY_LAST_CHANNEL]?.takeIf { it > 0 },
            audioDelayMs = (prefs[KEY_AUDIO_DELAY] ?: 0).coerceIn(0, 2000),
            backgroundAudio = prefs[KEY_BACKGROUND_AUDIO] ?: false,
            arrowAction = enumOrDefault(prefs[KEY_ARROW_ACTION], ArrowAction.Zap),
            playbackEngine = enumOrDefault(prefs[KEY_PLAYBACK_ENGINE], PlaybackEngine.Media3),
            tunneledPlayback = prefs[KEY_TUNNELED] ?: false,
            forceDisplayMode = prefs[KEY_FORCE_DISPLAY_MODE] ?: false,
            videoSharpening = prefs[KEY_SHARPENING] ?: false,
            imagePreset = enumOrDefault(prefs[KEY_IMAGE_PRESET], ImagePreset.Standard),
            liveTargetOffsetMs = (prefs[KEY_LIVE_OFFSET] ?: 0).coerceIn(0, 60_000),
            floatingSdCap = prefs[KEY_FLOATING_SD_CAP] ?: false,
            recordingStorage = enumOrDefault(prefs[KEY_RECORDING_STORAGE], RecordingStorage.INTERNAL),
            remoteButtons = RemoteButtonMappings.decode(prefs[KEY_REMOTE_BUTTONS]),
            liveVolumeLeveling = prefs[KEY_LIVE_VOLUME_LEVELING] ?: false,
            liveDialogueEnhancement = prefs[KEY_LIVE_DIALOGUE_ENHANCEMENT] ?: false,
        )
    }

    suspend fun setThemeMode(value: ThemeMode) = put(KEY_THEME_MODE, value.name)

    suspend fun setTmdbApiKey(value: String) = put(KEY_TMDB_KEY, value.trim())

    suspend fun setRemoteControl(enabled: Boolean) = put(KEY_REMOTE_CONTROL, enabled)

    suspend fun setRemoteControlPin(pin: String) = put(KEY_REMOTE_PIN, pin.trim())

    suspend fun setRemoteControlDeviceId(id: String) = put(KEY_REMOTE_DEVICE_ID, id.trim())

    suspend fun setPrimaryAccent(value: AccentColor) = put(KEY_PRIMARY_ACCENT, value.name)

    suspend fun setSecondaryAccent(value: AccentColor) = put(KEY_SECONDARY_ACCENT, value.name)

    suspend fun setHardwareDecoding(value: Boolean) = put(KEY_HARDWARE_DECODING, value)

    suspend fun setLowLatencyMode(value: Boolean) = put(KEY_LOW_LATENCY, value)

    suspend fun setMatchDisplayFrameRate(value: Boolean) = put(KEY_MATCH_FRAME_RATE, value)

    suspend fun setTrustUnknownCertificates(value: Boolean) = put(KEY_TRUST_CERTS, value)

    suspend fun setBufferSize(ms: Int) = put(KEY_BUFFER_SIZE, ms.coerceIn(500, 10_000))

    suspend fun setLiveRewind(mb: Int) = put(KEY_LIVE_REWIND_MB, mb.coerceIn(0, 512))

    suspend fun setTimeshiftEnabled(enabled: Boolean) = put(KEY_TIMESHIFT, enabled)

    suspend fun setTimeshiftStorage(storage: TimeshiftStorage) =
        put(KEY_TIMESHIFT_STORAGE, storage.name)

    suspend fun setTimeshiftMb(mb: Int) = put(KEY_TIMESHIFT_MB, mb.coerceIn(32, 4_096))

    private fun String?.toTimeshiftStorage(): TimeshiftStorage =
        TimeshiftStorage.entries.firstOrNull { it.name == this } ?: TimeshiftStorage.Disk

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

    suspend fun setSubtitlesEnabled(value: Boolean) = put(KEY_SUBTITLES, value)

    suspend fun setSubtitleTextScale(value: Float) = put(KEY_SUBTITLE_SCALE, value.coerceIn(0.6f, 1.6f))

    suspend fun setSubtitleColor(value: SubtitleColor) = put(KEY_SUBTITLE_COLOR, value.name)

    suspend fun setSubtitleEdge(value: SubtitleEdge) = put(KEY_SUBTITLE_EDGE, value.name)

    suspend fun setScreenBrightness(value: ScreenBrightness) = put(KEY_SCREEN_BRIGHTNESS, value.name)

    suspend fun setNightMode(value: Boolean) = put(KEY_NIGHT_MODE, value)

    suspend fun setGuideTextScale(value: Float) = put(KEY_GUIDE_TEXT_SCALE, value.coerceIn(1f, 1.5f))

    suspend fun setLockSettings(value: Boolean) = put(KEY_LOCK_SETTINGS, value)

    suspend fun setResumeLastChannel(value: Boolean) = put(KEY_RESUME_LAST, value)

    suspend fun setLastChannel(id: Long?) = put(KEY_LAST_CHANNEL, id ?: 0L)

    suspend fun setAudioDelay(ms: Int) = put(KEY_AUDIO_DELAY, ms.coerceIn(0, 2000))

    /**
     * The radio-sync delay saved for a live channel, in milliseconds.
     *
     * A channel keeps its own delay. A channel without an entry uses the last
     * delay the viewer set on any channel, and a fresh install starts at 0.
     * Values are clamped to the engine's 0..30 s range.
     */
    suspend fun radioDelayMs(channelId: Long?): Int {
        val saved = decodeRadioDelays(dataStore.data.first()[KEY_RADIO_DELAYS])
        return (saved.perChannel[channelId] ?: saved.fallbackMs)
            .coerceIn(0, RadioDelayProcessor.MAX_DELAY_MS)
    }

    /**
     * Remembers [delayMs] for [channelId], on the engine's half-second grid.
     * It also becomes the fallback of the next channel without a saved one.
     */
    suspend fun setRadioDelayMs(channelId: Long?, delayMs: Int) {
        val step = RadioDelayProcessor.DELAY_STEP_MS
        val clamped = (delayMs.coerceIn(0, RadioDelayProcessor.MAX_DELAY_MS) + step / 2) /
            step * step
        dataStore.edit { prefs ->
            val saved = decodeRadioDelays(prefs[KEY_RADIO_DELAYS])
            val perChannel = if (channelId == null) {
                saved.perChannel
            } else {
                saved.perChannel + (channelId to clamped)
            }
            prefs[KEY_RADIO_DELAYS] = encodeRadioDelays(SavedRadioDelays(perChannel, clamped))
        }
    }

    suspend fun setLiveVolumeLeveling(value: Boolean) = put(KEY_LIVE_VOLUME_LEVELING, value)

    suspend fun setLiveDialogueEnhancement(value: Boolean) =
        put(KEY_LIVE_DIALOGUE_ENHANCEMENT, value)

    suspend fun setBackgroundAudio(value: Boolean) = put(KEY_BACKGROUND_AUDIO, value)

    suspend fun setArrowAction(value: ArrowAction) = put(KEY_ARROW_ACTION, value.name)

    suspend fun setPlaybackEngine(value: PlaybackEngine) = put(KEY_PLAYBACK_ENGINE, value.name)

    suspend fun setTunneledPlayback(value: Boolean) = put(KEY_TUNNELED, value)

    suspend fun setForceDisplayMode(value: Boolean) = put(KEY_FORCE_DISPLAY_MODE, value)

    suspend fun setVideoSharpening(value: Boolean) = put(KEY_SHARPENING, value)

    suspend fun setImagePreset(value: ImagePreset) = put(KEY_IMAGE_PRESET, value.name)

    suspend fun setLiveTargetOffset(ms: Int) = put(KEY_LIVE_OFFSET, ms.coerceIn(0, 60_000))

    suspend fun setFloatingSdCap(value: Boolean) = put(KEY_FLOATING_SD_CAP, value)

    suspend fun setRecordingStorage(value: RecordingStorage) = put(KEY_RECORDING_STORAGE, value.name)

    /** Remaps one press of one button, keeping every other mapping. */
    suspend fun setRemoteButton(button: RemoteButton, kind: PressKind, action: RemoteAction) =
        dataStore.edit { prefs ->
            val current = RemoteButtonMappings.decode(prefs[KEY_REMOTE_BUTTONS])
            prefs[KEY_REMOTE_BUTTONS] = current
                .with(button, current.mapping(button).with(kind, action))
                .encode()
        }

    /** Restores a whole mapping set, used by the backup restore. */
    suspend fun setRemoteButtons(mappings: RemoteButtonMappings) =
        put(KEY_REMOTE_BUTTONS, mappings.encode())

    /** Back to the stock remote: every button keeps its built-in behaviour. */
    suspend fun resetRemoteButtons() = put(KEY_REMOTE_BUTTONS, "")

    private suspend fun <T> put(key: Preferences.Key<T>, value: T) {
        dataStore.edit { it[key] = value }
    }

    /**
     * Everything radio sync remembers, in one small value: the fallback delay
     * and the per-channel entries that override it.
     */
    private data class SavedRadioDelays(
        val perChannel: Map<Long, Int> = emptyMap(),
        val fallbackMs: Int = 0,
    )

    /** One preference value: `fallback;id=ms,id=ms`, read and written as a whole. */
    private fun encodeRadioDelays(delays: SavedRadioDelays): String = buildString {
        append(delays.fallbackMs)
        delays.perChannel.forEach { (id, ms) -> append(';').append(id).append('=').append(ms) }
    }

    private fun decodeRadioDelays(raw: String?): SavedRadioDelays {
        if (raw.isNullOrBlank()) return SavedRadioDelays()
        val parts = raw.split(';')
        val fallback = parts.firstOrNull()?.toIntOrNull() ?: 0
        val perChannel = parts.drop(1).mapNotNull { entry ->
            val id = entry.substringBefore('=').toLongOrNull() ?: return@mapNotNull null
            val ms = entry.substringAfter('=', "").toIntOrNull() ?: return@mapNotNull null
            id to ms
        }.toMap()
        return SavedRadioDelays(perChannel, fallback)
    }

    private fun String?.toThemeMode(): ThemeMode = enumOrDefault(this, ThemeMode.Dark)

    private fun String?.toOutputFormat(): OutputFormat = enumOrDefault(this, OutputFormat.TS)

    companion object {
        const val DEFAULT_BUFFER_MS = 1500
        const val DEFAULT_LIVE_REWIND_MB = 64
        const val DEFAULT_TIMESHIFT_MB = 256

        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_TMDB_KEY = stringPreferencesKey("tmdb_api_key")
    private val KEY_REMOTE_CONTROL = booleanPreferencesKey("remote_control_enabled")
    private val KEY_REMOTE_PIN = stringPreferencesKey("remote_control_pin")
    private val KEY_REMOTE_DEVICE_ID = stringPreferencesKey("remote_control_device_id")
        private val KEY_PRIMARY_ACCENT = stringPreferencesKey("primary_accent")
        private val KEY_SECONDARY_ACCENT = stringPreferencesKey("secondary_accent")
        private val KEY_HARDWARE_DECODING = booleanPreferencesKey("hardware_decoding")
        private val KEY_LOW_LATENCY = booleanPreferencesKey("low_latency_mode")
        private val KEY_MATCH_FRAME_RATE = booleanPreferencesKey("match_display_frame_rate")
        private val KEY_TRUST_CERTS = booleanPreferencesKey("trust_unknown_certificates")
        private val KEY_BUFFER_SIZE = intPreferencesKey("buffer_size_ms")
        private val KEY_LIVE_REWIND_MB = intPreferencesKey("live_rewind_mb")
        private val KEY_TIMESHIFT = booleanPreferencesKey("timeshift_enabled")
        private val KEY_TIMESHIFT_STORAGE = stringPreferencesKey("timeshift_storage")
        private val KEY_TIMESHIFT_MB = intPreferencesKey("timeshift_mb")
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
        private val KEY_SUBTITLES = booleanPreferencesKey("subtitles_enabled")
        private val KEY_SUBTITLE_SCALE = floatPreferencesKey("subtitle_text_scale")
        private val KEY_SUBTITLE_COLOR = stringPreferencesKey("subtitle_color")
        private val KEY_SUBTITLE_EDGE = stringPreferencesKey("subtitle_edge")
        private val KEY_SCREEN_BRIGHTNESS = stringPreferencesKey("screen_brightness")
        private val KEY_NIGHT_MODE = booleanPreferencesKey("night_mode")
        private val KEY_GUIDE_TEXT_SCALE = floatPreferencesKey("guide_text_scale")
        private val KEY_LOCK_SETTINGS = booleanPreferencesKey("lock_settings")
        private val KEY_RESUME_LAST = booleanPreferencesKey("resume_last_channel")
        private val KEY_LAST_CHANNEL = longPreferencesKey("last_channel_id")
        private val KEY_AUDIO_DELAY = intPreferencesKey("audio_delay_ms")
        private val KEY_BACKGROUND_AUDIO = booleanPreferencesKey("background_audio")
        private val KEY_ARROW_ACTION = stringPreferencesKey("arrow_action")
        private val KEY_PLAYBACK_ENGINE = stringPreferencesKey("playback_engine")
        private val KEY_TUNNELED = booleanPreferencesKey("tunneled_playback")
        private val KEY_FORCE_DISPLAY_MODE = booleanPreferencesKey("force_display_mode")
        private val KEY_SHARPENING = booleanPreferencesKey("video_sharpening")
        private val KEY_IMAGE_PRESET = stringPreferencesKey("image_preset")
        private val KEY_LIVE_OFFSET = intPreferencesKey("live_target_offset_ms")
        private val KEY_FLOATING_SD_CAP = booleanPreferencesKey("floating_sd_cap")
        private val KEY_RECORDING_STORAGE = stringPreferencesKey("recording_storage")
        private val KEY_REMOTE_BUTTONS = stringPreferencesKey("remote_buttons")
        private val KEY_LIVE_VOLUME_LEVELING = booleanPreferencesKey("live_volume_leveling")
        private val KEY_LIVE_DIALOGUE_ENHANCEMENT =
            booleanPreferencesKey("live_dialogue_enhancement")
        private val KEY_RADIO_DELAYS = stringPreferencesKey("radio_sync_delays")
    }
}
