package com.iptvplayer.core.data.backup

import com.iptvplayer.core.data.model.Favourite
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Profile
import com.iptvplayer.core.data.model.Reminder
import com.iptvplayer.core.data.prefs.AppSettings
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.repo.FavouriteRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
import com.iptvplayer.core.data.repo.ProfileRepository
import com.iptvplayer.core.data.repo.ReminderRepository
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class BackupPlaylist(
    val name: String,
    val type: String,
    val url: String,
    val username: String? = null,
    val password: String? = null,
    val mac: String? = null,
    val epgUrl: String? = null,
    val userAgent: String? = null,
    val autoRefresh: Boolean = true,
)

@Serializable
data class BackupFavourite(val playlistIndex: Int, val uid: String, val kind: String)

@Serializable
data class BackupReminder(
    val playlistIndex: Int,
    val uid: String,
    val xmltvChannelId: String,
    val title: String,
    val startUtc: Long,
    val fireAt: Long,
)

@Serializable
data class BackupProfile(
    val name: String,
    val avatarIndex: Int = 0,
    val pin: String? = null,
    val isDefault: Boolean = false,
)

@Serializable
data class BackupSettings(
    val themeMode: String,
    val useHardwareDecoding: Boolean,
    val bufferSizeMs: Int,
    val lowLatencyMode: Boolean,
    val userAgent: String,
    val outputFormat: String,
    val autoRefreshEnabled: Boolean,
    val refreshIntervalHours: Int,
    val epgSyncEnabled: Boolean,
    val epgDaysToKeep: Int,
    val keepEpgHistoryHours: Int,
    val preferredAudioLanguage: String,
    val parentalPin: String?,
)

@Serializable
data class Backup(
    val version: Int = 1,
    val playlists: List<BackupPlaylist> = emptyList(),
    val favourites: List<BackupFavourite> = emptyList(),
    val reminders: List<BackupReminder> = emptyList(),
    val profiles: List<BackupProfile> = emptyList(),
    val settings: BackupSettings? = null,
)

@Singleton
class BackupManager @Inject constructor(
    private val playlists: PlaylistRepository,
    private val favourites: FavouriteRepository,
    private val reminders: ReminderRepository,
    private val profiles: ProfileRepository,
    private val settings: SettingsRepository,
) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    suspend fun export(): String {
        val playlistRows = playlists.playlists()
        val backupPlaylists = playlistRows.map { p ->
            BackupPlaylist(
                name = p.name,
                type = p.type.name,
                url = p.url,
                username = p.username,
                password = p.password,
                mac = p.mac,
                epgUrl = p.epgUrl,
                userAgent = p.userAgent,
                autoRefresh = p.autoRefresh,
            )
        }
        val settingsSnapshot = settings.settings.first()
        val backupSettings = BackupSettings(
            themeMode = settingsSnapshot.themeMode.name,
            useHardwareDecoding = settingsSnapshot.useHardwareDecoding,
            bufferSizeMs = settingsSnapshot.bufferSizeMs,
            lowLatencyMode = settingsSnapshot.lowLatencyMode,
            userAgent = settingsSnapshot.userAgent,
            outputFormat = settingsSnapshot.outputFormat.name,
            autoRefreshEnabled = settingsSnapshot.autoRefreshEnabled,
            refreshIntervalHours = settingsSnapshot.refreshIntervalHours,
            epgSyncEnabled = settingsSnapshot.epgSyncEnabled,
            epgDaysToKeep = settingsSnapshot.epgDaysToKeep,
            keepEpgHistoryHours = settingsSnapshot.keepEpgHistoryHours,
            preferredAudioLanguage = settingsSnapshot.preferredAudioLanguage,
            parentalPin = settingsSnapshot.parentalPin,
        )

        // Profiles: read current list
        // (ProfileRepository.observeAll is a Flow; collect first)
        val profileList = profiles.observeAll().first()
        val backupProfiles = profileList.map { p ->
            BackupProfile(name = p.name, avatarIndex = p.avatarIndex, pin = p.pin, isDefault = p.isDefault)
        }

        val backup = Backup(
            playlists = backupPlaylists,
            profiles = backupProfiles,
            settings = backupSettings,
        )
        return json.encodeToString(backup)
    }

    suspend fun import(raw: String) {
        val backup = json.decodeFromString<Backup>(raw)
        // Clear existing data.
        // (Playlists cascade-delete streams/epg/favourites/reminders.)
        for (p in playlists.playlists()) playlists.delete(p.id)

        // Restore profiles.
        for (p in backup.profiles) {
            profiles.add(Profile(name = p.name, avatarIndex = p.avatarIndex, pin = p.pin, isDefault = p.isDefault))
        }

        // Restore playlists + import.
        val newPlaylistIds = mutableListOf<Long>()
        for (bp in backup.playlists) {
            val type = runCatching { PlaylistType.valueOf(bp.type) }.getOrDefault(PlaylistType.M3U)
            val draft = com.iptvplayer.core.data.repo.PlaylistDraft(
                name = bp.name,
                type = type,
                url = bp.url,
                username = bp.username,
                password = bp.password,
                epgUrl = bp.epgUrl,
                userAgent = bp.userAgent,
                autoRefresh = bp.autoRefresh,
            )
            // mac is not in PlaylistDraft; set it after via update. For now skip mac.
            val id = playlists.addAndImport(draft)
            newPlaylistIds += id
        }

        // Apply settings.
        backup.settings?.let { s ->
            settings.setThemeMode(com.iptvplayer.core.data.prefs.ThemeMode.valueOf(s.themeMode))
            settings.setHardwareDecoding(s.useHardwareDecoding)
            settings.setBufferSize(s.bufferSizeMs)
            settings.setLowLatencyMode(s.lowLatencyMode)
            settings.setUserAgent(s.userAgent)
            settings.setOutputFormat(com.iptvplayer.core.data.prefs.OutputFormat.valueOf(s.outputFormat))
            settings.setAutoRefresh(s.autoRefreshEnabled)
            settings.setRefreshIntervalHours(s.refreshIntervalHours)
            settings.setEpgSync(s.epgSyncEnabled)
            settings.setEpgDaysToKeep(s.epgDaysToKeep)
            settings.setKeepEpgHistoryHours(s.keepEpgHistoryHours)
            settings.setPreferredAudioLanguage(s.preferredAudioLanguage)
            settings.setParentalPin(s.parentalPin)
        }
    }
}
