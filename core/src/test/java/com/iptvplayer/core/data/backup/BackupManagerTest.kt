package com.iptvplayer.core.data.backup

import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.prefs.ButtonMapping
import com.iptvplayer.core.data.prefs.OutputFormat
import com.iptvplayer.core.data.prefs.RemoteAction
import com.iptvplayer.core.data.prefs.RemoteButton
import com.iptvplayer.core.data.prefs.RemoteButtonMappings
import com.iptvplayer.core.data.prefs.ThemeMode
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure restore-mapping logic, reachable without a device.
 *
 * A backup file can come from an older build or a different language pack, so
 * an unknown value must fall back to a default instead of crashing the restore,
 * and a Stalker playlist must keep its MAC (stored in the username column).
 */
class BackupManagerTest {

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    @Test
    fun `an unknown theme mode falls back to the default`() {
        assertEquals(ThemeMode.Dark, backupThemeMode("Comic Sans Mode"))
        assertEquals(ThemeMode.Dark, backupThemeMode(null))
        assertEquals(ThemeMode.Light, backupThemeMode("Light"))
        assertEquals(ThemeMode.System, backupThemeMode("System"))
    }

    @Test
    fun `an unknown output format falls back to TS`() {
        assertEquals(OutputFormat.TS, backupOutputFormat("MPEG-4"))
        assertEquals(OutputFormat.TS, backupOutputFormat(null))
        assertEquals(OutputFormat.HLS, backupOutputFormat("HLS"))
    }

    @Test
    fun `a backup written before the new settings still loads`() {
        // Exactly the shape the previous build wrote: no frame rate, no
        // certificates. A restore from a phone must not fail on the fields it
        // never knew about.
        val old = """
            {
              "version": 1,
              "settings": {
                "themeMode": "Dark",
                "useHardwareDecoding": true,
                "bufferSizeMs": 3000,
                "lowLatencyMode": false,
                "userAgent": "IPTVPlayer/0.1 (Android)",
                "outputFormat": "TS",
                "autoRefreshEnabled": true,
                "refreshIntervalHours": 6,
                "epgSyncEnabled": true,
                "epgDaysToKeep": 3,
                "keepEpgHistoryHours": 12,
                "preferredAudioLanguage": "",
                "parentalPin": null
              }
            }
        """.trimIndent()

        val backup = json.decodeFromString<Backup>(old)

        assertEquals(true, backup.settings?.matchDisplayFrameRate)
        assertEquals(false, backup.settings?.trustUnknownCertificates)
        // Settings added after that file was written keep their defaults.
        assertEquals(false, backup.settings?.subtitlesEnabled)
        assertEquals(1f, backup.settings?.subtitleTextScale ?: 0f, 0.0001f)
        assertEquals("White", backup.settings?.subtitleColor)
        assertEquals("Zap", backup.settings?.arrowAction)
        assertEquals("INTERNAL", backup.settings?.recordingStorage)
        // Timeshift is opt-in: a file that predates the field restores it off.
        assertEquals(false, backup.settings?.timeshiftEnabled)
    }

    @Test
    fun `a playlist entry keeps its extra epg sources`() {
        val draft = backupPlaylistToDraft(
            BackupPlaylist(
                name = "p",
                type = "M3U",
                url = "http://host/list.m3u",
                epgUrl = "http://a/epg.xml",
                epgUrls = "http://b/epg.xml\nhttp://c/epg.xml",
            ),
        )

        assertEquals("http://a/epg.xml", draft.epgUrl)
        assertEquals("http://b/epg.xml\nhttp://c/epg.xml", draft.epgUrls)
    }

    @Test
    fun `an unknown playlist type falls back to M3U`() {
        assertEquals(PlaylistType.M3U, backupPlaylistType("RSS Feed"))
        assertEquals(PlaylistType.M3U, backupPlaylistType(null))
        assertEquals(PlaylistType.XTREAM, backupPlaylistType("XTREAM"))
    }

    @Test
    fun `a Stalker playlist restores the MAC into the username column`() {
        val draft = backupPlaylistToDraft(
            BackupPlaylist(
                name = "Portal",
                type = "STALKER",
                url = "http://portal.example/c/",
                username = null,
                mac = "00:1A:79:AA:BB:CC",
            ),
        )

        assertEquals("00:1A:79:AA:BB:CC", draft.username)
        assertEquals(PlaylistType.STALKER, draft.type)
    }

    @Test
    fun `a playlist entry keeps its explicit username`() {
        val draft = backupPlaylistToDraft(
            BackupPlaylist(
                name = "Panel",
                type = "XTREAM",
                url = "http://panel.example",
                username = "user",
                password = "pass",
            ),
        )

        assertEquals("user", draft.username)
        assertEquals("pass", draft.password)
    }

    @Test
    fun `a backup written before the custom remote still loads`() {
        // The field is absent: the restore must read it as the stock remote.
        val old = """
            {
              "version": 1,
              "settings": {
                "themeMode": "Dark",
                "useHardwareDecoding": true,
                "bufferSizeMs": 3000,
                "lowLatencyMode": false,
                "userAgent": "",
                "outputFormat": "TS",
                "autoRefreshEnabled": true,
                "refreshIntervalHours": 6,
                "epgSyncEnabled": true,
                "epgDaysToKeep": 3,
                "keepEpgHistoryHours": 12,
                "preferredAudioLanguage": "",
                "parentalPin": null
              }
            }
        """.trimIndent()

        val backup = json.decodeFromString<Backup>(old)

        assertEquals("", backup.settings?.remoteButtons)
        assertEquals(
            RemoteButtonMappings.Default,
            RemoteButtonMappings.decode(backup.settings?.remoteButtons),
        )
    }

    @Test
    fun `the custom remote survives a backup round trip`() {
        val mappings = RemoteButtonMappings.Default
            .with(RemoteButton.Ok, ButtonMapping(long = RemoteAction.OpenChannelList))
            .with(RemoteButton.ChannelUp, ButtonMapping(short = RemoteAction.NextChannel))
        val settings = BackupSettings(
            themeMode = "Dark",
            useHardwareDecoding = true,
            bufferSizeMs = 1500,
            lowLatencyMode = false,
            userAgent = "",
            outputFormat = "TS",
            autoRefreshEnabled = true,
            refreshIntervalHours = 6,
            epgSyncEnabled = true,
            epgDaysToKeep = 3,
            keepEpgHistoryHours = 12,
            preferredAudioLanguage = "",
            parentalPin = null,
            remoteButtons = mappings.encode(),
        )

        val written = Json.encodeToString(Backup(settings = settings))
        val restored = json.decodeFromString<Backup>(written).settings

        assertEquals(mappings, RemoteButtonMappings.decode(restored?.remoteButtons))
    }

    @Test
    fun `a backup written before the live audio settings still loads`() {
        // The fields are absent: an older file must restore as "both off",
        // which is also the default of the app.
        val old = """
            {
              "version": 1,
              "settings": {
                "themeMode": "Dark",
                "useHardwareDecoding": true,
                "bufferSizeMs": 3000,
                "lowLatencyMode": false,
                "userAgent": "",
                "outputFormat": "TS",
                "autoRefreshEnabled": true,
                "refreshIntervalHours": 6,
                "epgSyncEnabled": true,
                "epgDaysToKeep": 3,
                "keepEpgHistoryHours": 12,
                "preferredAudioLanguage": "",
                "parentalPin": null
              }
            }
        """.trimIndent()

        val backup = json.decodeFromString<Backup>(old)

        assertEquals(false, backup.settings?.liveVolumeLeveling)
        assertEquals(false, backup.settings?.liveDialogueEnhancement)
    }

    @Test
    fun `an explicit timeshift on survives a backup round trip`() {
        val settings = BackupSettings(
            themeMode = "Dark",
            useHardwareDecoding = true,
            bufferSizeMs = 1500,
            lowLatencyMode = false,
            userAgent = "",
            outputFormat = "TS",
            autoRefreshEnabled = true,
            refreshIntervalHours = 6,
            epgSyncEnabled = true,
            epgDaysToKeep = 3,
            keepEpgHistoryHours = 12,
            preferredAudioLanguage = "",
            parentalPin = null,
            timeshiftEnabled = true,
        )

        // Defaults are not written: an explicit true must still be, now that
        // the field defaults to false.
        val written = Json.encodeToString(Backup(settings = settings))
        assertTrue("explicit true was dropped as a default: $written", written.contains("timeshiftEnabled"))
        val restored = json.decodeFromString<Backup>(written).settings

        assertEquals(true, restored?.timeshiftEnabled)
    }

    @Test
    fun `the live audio settings survive a backup round trip`() {
        val settings = BackupSettings(
            themeMode = "Dark",
            useHardwareDecoding = true,
            bufferSizeMs = 1500,
            lowLatencyMode = false,
            userAgent = "",
            outputFormat = "TS",
            autoRefreshEnabled = true,
            refreshIntervalHours = 6,
            epgSyncEnabled = true,
            epgDaysToKeep = 3,
            keepEpgHistoryHours = 12,
            preferredAudioLanguage = "",
            parentalPin = null,
            liveVolumeLeveling = true,
            liveDialogueEnhancement = true,
        )

        val written = Json.encodeToString(Backup(settings = settings))
        val restored = json.decodeFromString<Backup>(written).settings

        assertEquals(true, restored?.liveVolumeLeveling)
        assertEquals(true, restored?.liveDialogueEnhancement)
    }
}
