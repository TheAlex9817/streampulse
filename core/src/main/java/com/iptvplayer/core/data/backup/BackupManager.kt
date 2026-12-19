package com.iptvplayer.core.data.backup

import androidx.room.withTransaction
import com.iptvplayer.core.common.enumOrDefault
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.common.RecordingStorage
import com.iptvplayer.core.common.ScreenBrightness
import com.iptvplayer.core.common.SubtitleColor
import com.iptvplayer.core.common.SubtitleEdge
import com.iptvplayer.core.data.model.Favourite
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Profile
import com.iptvplayer.core.data.model.Reminder
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.ArrowAction
import com.iptvplayer.core.data.prefs.AccentColor
import com.iptvplayer.core.data.prefs.ImagePreset
import com.iptvplayer.core.data.prefs.PlaybackEngine
import com.iptvplayer.core.data.prefs.TimeshiftStorage
import com.iptvplayer.core.data.prefs.OutputFormat
import com.iptvplayer.core.data.prefs.RemoteButtonMappings
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.prefs.ThemeMode
import com.iptvplayer.core.data.repo.FavouriteRepository
import com.iptvplayer.core.data.repo.PlaylistDraft
import com.iptvplayer.core.data.repo.PlaylistRepository
import com.iptvplayer.core.data.repo.ProfileRepository
import com.iptvplayer.core.data.repo.ReminderRepository
import com.iptvplayer.core.data.repo.rethrowIfCancelled
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class BackupPlaylist(
    val name: String,
    val type: String,
    val url: String,
    val username: String? = null,
    val password: String? = null,
    // The Stalker MAC lives in the username column (see PlaylistDetector); the
    // extra field has a default, so older exported files still decode.
    val mac: String? = null,
    val epgUrl: String? = null,
    /** Extra guide sources, newline separated. */
    val epgUrls: String? = null,
    val userAgent: String? = null,
    val autoRefresh: Boolean = true,
    // Keeps a disabled playlist disabled after the restore; the default keeps
    // files exported by older builds valid.
    val enabled: Boolean = true,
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
    val liveRewindMb: Int = 64,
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
    // Added later, with a default so a backup from an older build still loads.
    val matchDisplayFrameRate: Boolean = true,
    val trustUnknownCertificates: Boolean = false,
    // Added later, all with defaults so an older backup still loads.
    val subtitlesEnabled: Boolean = false,
    val subtitleTextScale: Float = 1f,
    val subtitleColor: String = "White",
    val subtitleEdge: String = "Outline",
    val audioDelayMs: Int = 0,
    val backgroundAudio: Boolean = false,
    val arrowAction: String = "Zap",
    val screenBrightness: String = "System",
    val nightMode: Boolean = false,
    val videoSharpening: Boolean = false,
    val imagePreset: String = "Standard",
    val recordingStorage: String = "INTERNAL",
    // Added later. Device references (last playlist, profile or channel id) are
    // deliberately absent: they point at rows that may not survive a restore.
    val tmdbApiKey: String = "",
    val primaryAccent: String = "Emerald",
    val secondaryAccent: String = "Amber",
    // Matches the app default: timeshift is opt-in.
    val timeshiftEnabled: Boolean = false,
    val timeshiftStorage: String = "Disk",
    val timeshiftMb: Int = 256,
    val syncOnWifiOnly: Boolean = false,
    val multiviewLayout: String = "2x2",
    val multiviewChannels: String = "",
    val guideTextScale: Float = 1f,
    val lockSettings: Boolean = false,
    val resumeLastChannel: Boolean = false,
    val playbackEngine: String = "Media3",
    val tunneledPlayback: Boolean = false,
    val forceDisplayMode: Boolean = false,
    val liveTargetOffsetMs: Int = 0,
    val floatingSdCap: Boolean = false,
    // Encoded with RemoteButtonMappings: empty is the stock remote, so a file
    // from an older build restores the built-in keys.
    val remoteButtons: String = "",
    // Live-only audio stages, both off by default.
    val liveVolumeLeveling: Boolean = false,
    val liveDialogueEnhancement: Boolean = false,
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

/** These remapping helpers are top-level and `internal` so they stay
 * unit-testable without a device. */
internal fun backupThemeMode(value: String?): ThemeMode = enumOrDefault(value, ThemeMode.Dark)

internal fun backupOutputFormat(value: String?): OutputFormat = enumOrDefault(value, OutputFormat.TS)

internal fun backupPlaylistType(value: String?): PlaylistType = enumOrDefault(value, PlaylistType.M3U)

/**
 * A Stalker portal stores the MAC in the username column (see
 * [com.iptvplayer.core.data.importer.PlaylistDetector]), so the restore puts it
 * back there; otherwise the re-import would demand "a MAC address".
 */
internal fun backupPlaylistToDraft(bp: BackupPlaylist): PlaylistDraft = PlaylistDraft(
    name = bp.name,
    type = backupPlaylistType(bp.type),
    url = bp.url,
    username = bp.username?.takeIf { it.isNotBlank() } ?: bp.mac,
    password = bp.password,
    epgUrl = bp.epgUrl,
    epgUrls = bp.epgUrls,
    userAgent = bp.userAgent,
    autoRefresh = bp.autoRefresh,
)

/** Backup file format this build writes and understands. */
private const val CURRENT_VERSION = 1

@Singleton
class BackupManager @Inject constructor(
    private val playlists: PlaylistRepository,
    private val favourites: FavouriteRepository,
    private val reminders: ReminderRepository,
    private val profiles: ProfileRepository,
    private val settings: SettingsRepository,
    private val db: AppDatabase,
) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    suspend fun export(): String {
        // Disabled playlists belong in a backup too: they are users' sources.
        val playlistRows = playlists.allPlaylists()
        val indexByPlaylistId = HashMap<Long, Int>()
        playlistRows.forEachIndexed { index, p -> indexByPlaylistId[p.id] = index }
        val backupPlaylists = playlistRows.map { p ->
            val mac = p.mac ?: p.username?.takeIf { p.type == PlaylistType.STALKER && it.isNotBlank() }
            BackupPlaylist(
                name = p.name,
                type = p.type.name,
                url = p.url,
                username = p.username,
                password = p.password,
                mac = mac,
                epgUrl = p.epgUrl,
                epgUrls = p.epgUrls,
                userAgent = p.userAgent,
                autoRefresh = p.autoRefresh,
                enabled = p.enabled,
            )
        }

        // Favourites and reminders are keyed by (playlistId, uid); the backup
        // carries the playlist index instead of the row id so the restore can
        // remap them onto the freshly inserted playlists.
        // One query for every favourite row, instead of one per playlist and
        // kind (3 x N round trips through the flow API).
        val backupFavourites = favourites.all().mapNotNull { f ->
            val index = indexByPlaylistId[f.playlistId] ?: return@mapNotNull null
            BackupFavourite(playlistIndex = index, uid = f.uid, kind = f.kind.name)
        }
        val backupReminders = reminders.observeAll().first().mapNotNull { r ->
            val index = indexByPlaylistId[r.playlistId] ?: return@mapNotNull null
            BackupReminder(
                playlistIndex = index,
                uid = r.uid,
                xmltvChannelId = r.xmltvChannelId,
                title = r.title,
                startUtc = r.startUtc,
                fireAt = r.fireAt,
            )
        }

        val settingsSnapshot = settings.settings.first()
        val backupSettings = BackupSettings(
            themeMode = settingsSnapshot.themeMode.name,
            useHardwareDecoding = settingsSnapshot.useHardwareDecoding,
            bufferSizeMs = settingsSnapshot.bufferSizeMs,
            liveRewindMb = settingsSnapshot.liveRewindMb,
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
            matchDisplayFrameRate = settingsSnapshot.matchDisplayFrameRate,
            trustUnknownCertificates = settingsSnapshot.trustUnknownCertificates,
            subtitlesEnabled = settingsSnapshot.subtitlesEnabled,
            subtitleTextScale = settingsSnapshot.subtitleTextScale,
            subtitleColor = settingsSnapshot.subtitleColor.name,
            subtitleEdge = settingsSnapshot.subtitleEdge.name,
            audioDelayMs = settingsSnapshot.audioDelayMs,
            backgroundAudio = settingsSnapshot.backgroundAudio,
            arrowAction = settingsSnapshot.arrowAction.name,
            screenBrightness = settingsSnapshot.screenBrightness.name,
            nightMode = settingsSnapshot.nightMode,
            videoSharpening = settingsSnapshot.videoSharpening,
            imagePreset = settingsSnapshot.imagePreset.name,
            recordingStorage = settingsSnapshot.recordingStorage.name,
            tmdbApiKey = settingsSnapshot.tmdbApiKey,
            primaryAccent = settingsSnapshot.primaryAccent.name,
            secondaryAccent = settingsSnapshot.secondaryAccent.name,
            timeshiftEnabled = settingsSnapshot.timeshiftEnabled,
            timeshiftStorage = settingsSnapshot.timeshiftStorage.name,
            timeshiftMb = settingsSnapshot.timeshiftMb,
            syncOnWifiOnly = settingsSnapshot.syncOnWifiOnly,
            multiviewLayout = settingsSnapshot.multiviewLayout,
            multiviewChannels = settingsSnapshot.multiviewChannels,
            guideTextScale = settingsSnapshot.guideTextScale,
            lockSettings = settingsSnapshot.lockSettings,
            resumeLastChannel = settingsSnapshot.resumeLastChannel,
            playbackEngine = settingsSnapshot.playbackEngine.name,
            tunneledPlayback = settingsSnapshot.tunneledPlayback,
            forceDisplayMode = settingsSnapshot.forceDisplayMode,
            liveTargetOffsetMs = settingsSnapshot.liveTargetOffsetMs,
            floatingSdCap = settingsSnapshot.floatingSdCap,
            remoteButtons = settingsSnapshot.remoteButtons.encode(),
            liveVolumeLeveling = settingsSnapshot.liveVolumeLeveling,
            liveDialogueEnhancement = settingsSnapshot.liveDialogueEnhancement,
        )

        val profileList = profiles.observeAll().first()
        val backupProfiles = profileList.map { p ->
            BackupProfile(name = p.name, avatarIndex = p.avatarIndex, pin = p.pin, isDefault = p.isDefault)
        }

        val backup = Backup(
            playlists = backupPlaylists,
            favourites = backupFavourites,
            reminders = backupReminders,
            profiles = backupProfiles,
            settings = backupSettings,
        )
        return json.encodeToString(backup)
    }

    suspend fun import(raw: String) {
        val backup = json.decodeFromString<Backup>(raw)
        // A file written by a newer build may carry fields this build cannot
        // honour; restoring it half-way is worse than failing up front.
        if (backup.version > CURRENT_VERSION) {
            throw IOException(
                "This backup was written by a newer version of the app (format ${backup.version}).",
            )
        }

        // Nothing is deleted until the new data is proven good: a restore that
        // wipes the library before the imports succeed destroys it halfway.
        val oldPlaylists = if (backup.playlists.isNotEmpty()) playlists.allPlaylists() else emptyList()
        val oldProfiles = if (backup.profiles.isNotEmpty()) profiles.observeAll().first() else emptyList()

        val newIds = arrayOfNulls<Long>(backup.playlists.size)
        val failures = ArrayList<String>()
        for ((index, bp) in backup.playlists.withIndex()) {
            try {
                val id = playlists.addAndImport(backupPlaylistToDraft(bp))
                newIds[index] = id
                if (!bp.enabled) {
                    // addAndImport always inserts enabled; the exported state
                    // is applied afterwards so the restore keeps it.
                    playlists.playlist(id)?.let { row -> playlists.update(row.copy(enabled = false)) }
                }
            } catch (e: Exception) {
                rethrowIfCancelled(e)
                failures += "${bp.name}: ${e.message?.takeIf { it.isNotBlank() } ?: "the import failed"}"
            }
        }

        // Profiles, watch history and the restored rows are replaced in one
        // transaction: a failure halfway must not leave a mix of old and new.
        // The playlist imports above stay outside on purpose: they download over
        // the network and must not hold the write lock.
        db.withTransaction {
            // New profiles are in place first; the old rows are duplicates now.
            for (p in backup.profiles) {
                profiles.add(Profile(name = p.name, avatarIndex = p.avatarIndex, pin = p.pin, isDefault = p.isDefault))
            }
            oldProfiles.forEach { db.profileDao().delete(it.id) }
            if (backup.profiles.isNotEmpty()) {
                // Watch history is not part of a backup and points at the
                // profiles that just disappeared: kept, it would surface
                // "continue watching" rows for people who no longer exist.
                // A backup without profiles leaves the current profiles alone,
                // so their history must stay too.
                db.watchHistoryDao().clear()
            }

            // Old rows would duplicate the restored ones (and cascade identical
            // streams/favourites). Only rows of playlists that just failed to
            // import are kept, so their channel list is not lost, and only when
            // this library actually held the same source.
            val survivors = ArrayList<Playlist>()
            for (old in oldPlaylists) {
                val kept = backup.playlists.withIndex().any { (index, bp) ->
                    newIds[index] == null && oldMatchesBackup(old, bp)
                }
                if (kept) {
                    survivors += old
                } else {
                    db.playlistDao().deleteById(old.id)
                }
            }

            val idByIndex = HashMap<Int, Long>()
            backup.playlists.forEachIndexed { index, bp ->
                val newId = newIds[index]
                when {
                    newId != null -> idByIndex[index] = newId
                    else -> survivors.firstOrNull { oldMatchesBackup(it, bp) }?.let { idByIndex[index] = it.id }
                }
            }

            for (f in backup.favourites) {
                val kind = StreamKind.entries.firstOrNull { it.name == f.kind } ?: continue
                val playlistId = idByIndex[f.playlistIndex] ?: continue
                db.favouriteDao().insert(Favourite(playlistId = playlistId, uid = f.uid, kind = kind))
            }
            for (r in backup.reminders) {
                val playlistId = idByIndex[r.playlistIndex] ?: continue
                db.reminderDao().insert(
                    Reminder(
                        playlistId = playlistId,
                        uid = r.uid,
                        xmltvChannelId = r.xmltvChannelId,
                        title = r.title,
                        startUtc = r.startUtc,
                        fireAt = r.fireAt,
                    ),
                )
            }
        }

        // Apply settings last: an unreadable value is safely defaulted, so an
        // unknown enum never aborts a restore that already wrote the playlists.
        backup.settings?.let { s ->
            settings.setThemeMode(backupThemeMode(s.themeMode))
            settings.setHardwareDecoding(s.useHardwareDecoding)
            settings.setBufferSize(s.bufferSizeMs)
            settings.setLiveRewind(s.liveRewindMb)
            settings.setLowLatencyMode(s.lowLatencyMode)
            settings.setUserAgent(s.userAgent)
            settings.setOutputFormat(backupOutputFormat(s.outputFormat))
            settings.setAutoRefresh(s.autoRefreshEnabled)
            settings.setRefreshIntervalHours(s.refreshIntervalHours)
            settings.setEpgSync(s.epgSyncEnabled)
            settings.setEpgDaysToKeep(s.epgDaysToKeep)
            settings.setKeepEpgHistoryHours(s.keepEpgHistoryHours)
            settings.setPreferredAudioLanguage(s.preferredAudioLanguage)
            settings.setParentalPin(s.parentalPin)
            settings.setMatchDisplayFrameRate(s.matchDisplayFrameRate)
            settings.setTrustUnknownCertificates(s.trustUnknownCertificates)
            settings.setSubtitlesEnabled(s.subtitlesEnabled)
            settings.setSubtitleTextScale(s.subtitleTextScale)
            settings.setSubtitleColor(enumOrDefault(s.subtitleColor, SubtitleColor.White))
            settings.setSubtitleEdge(enumOrDefault(s.subtitleEdge, SubtitleEdge.Outline))
            settings.setAudioDelay(s.audioDelayMs)
            settings.setBackgroundAudio(s.backgroundAudio)
            settings.setArrowAction(enumOrDefault(s.arrowAction, ArrowAction.Zap))
            settings.setScreenBrightness(enumOrDefault(s.screenBrightness, ScreenBrightness.System))
            settings.setNightMode(s.nightMode)
            settings.setVideoSharpening(s.videoSharpening)
            settings.setImagePreset(enumOrDefault(s.imagePreset, ImagePreset.Standard))
            settings.setRecordingStorage(enumOrDefault(s.recordingStorage, RecordingStorage.INTERNAL))
            settings.setTmdbApiKey(s.tmdbApiKey)
            settings.setPrimaryAccent(enumOrDefault(s.primaryAccent, AccentColor.Emerald))
            settings.setSecondaryAccent(enumOrDefault(s.secondaryAccent, AccentColor.Amber))
            settings.setTimeshiftEnabled(s.timeshiftEnabled)
            settings.setTimeshiftStorage(enumOrDefault(s.timeshiftStorage, TimeshiftStorage.Disk))
            settings.setTimeshiftMb(s.timeshiftMb)
            settings.setSyncOnWifiOnly(s.syncOnWifiOnly)
            settings.setMultiviewLayout(s.multiviewLayout)
            settings.setMultiviewChannels(s.multiviewChannels)
            settings.setGuideTextScale(s.guideTextScale)
            settings.setLockSettings(s.lockSettings)
            settings.setResumeLastChannel(s.resumeLastChannel)
            settings.setPlaybackEngine(enumOrDefault(s.playbackEngine, PlaybackEngine.Media3))
            settings.setTunneledPlayback(s.tunneledPlayback)
            settings.setForceDisplayMode(s.forceDisplayMode)
            settings.setLiveTargetOffset(s.liveTargetOffsetMs)
            settings.setFloatingSdCap(s.floatingSdCap)
            settings.setRemoteButtons(RemoteButtonMappings.decode(s.remoteButtons))
            settings.setLiveVolumeLeveling(s.liveVolumeLeveling)
            settings.setLiveDialogueEnhancement(s.liveDialogueEnhancement)
        }

        if (failures.isNotEmpty()) {
            throw IOException(
                "The restore kept the old channels, but these playlists failed to import: " +
                    failures.joinToString("; "),
            )
        }
    }
}

/** Whether an old row and a backed-up playlist are the same source. */
private fun oldMatchesBackup(old: Playlist, bp: BackupPlaylist): Boolean =
    old.type == backupPlaylistType(bp.type) &&
        old.url.trim() == bp.url.trim() &&
        (old.type != PlaylistType.STALKER || old.username?.trim() == bp.mac?.trim())
