package com.iptvplayer.core.data.backup

import com.iptvplayer.core.data.prefs.AppSettings
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The backup is only as good as its coverage: a setting the viewer changed and
 * the file does not carry is silently lost on the next phone.
 */
class BackupSettingsCoverageTest {

    /**
     * References to rows, not preferences: an id points at a playlist, profile or
     * channel that may not exist after a restore on another device.
     */
    private val deviceReferences = setOf(
        // References to rows that may not survive a restore.
        "lastPlaylistId", "activeProfileId", "lastChannelId",
        // Device-local and deliberately not in a backup: the remote PIN is a
        // secret, and enabling remote control is a choice made on this device.
        "remoteControlPin", "remoteControlEnabled", "remoteControlDeviceId",
    )

    private fun fields(type: Class<*>) = type.declaredFields
        .filterNot { it.isSynthetic || it.name == "Companion" }
        .map { it.name }
        .toSet()

    @Test
    fun `every setting the viewer can change is in the backup`() {
        val missing = fields(AppSettings::class.java) - deviceReferences - fields(BackupSettings::class.java)
        assertEquals("settings missing from BackupSettings", emptySet<String>(), missing)
    }

    @Test
    fun `the newer settings survive a write and a read`() {
        val settings = BackupSettings(
            themeMode = "Dark",
            useHardwareDecoding = true,
            bufferSizeMs = 1500,
            lowLatencyMode = false,
            userAgent = "ua",
            outputFormat = "TS",
            autoRefreshEnabled = true,
            refreshIntervalHours = 6,
            epgSyncEnabled = true,
            epgDaysToKeep = 3,
            keepEpgHistoryHours = 12,
            preferredAudioLanguage = "",
            parentalPin = null,
            tmdbApiKey = "key",
            primaryAccent = "Violet",
            secondaryAccent = "Teal",
            timeshiftEnabled = false,
            timeshiftStorage = "Ram",
            timeshiftMb = 128,
            syncOnWifiOnly = true,
            multiviewLayout = "3x3",
            multiviewChannels = "1,2",
            guideTextScale = 1.2f,
            lockSettings = true,
            resumeLastChannel = true,
            playbackEngine = "External",
            tunneledPlayback = true,
            forceDisplayMode = true,
            liveTargetOffsetMs = 4000,
            floatingSdCap = true,
        )
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val restored = json.decodeFromString<Backup>(
            json.encodeToString(Backup(settings = settings)),
        ).settings
        assertEquals(settings, restored)
    }
}
