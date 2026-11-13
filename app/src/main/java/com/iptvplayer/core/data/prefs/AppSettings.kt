package com.iptvplayer.core.data.prefs

enum class ThemeMode { Dark, Light, System }

/** Live stream container asked from an Xtream panel. */
enum class OutputFormat { TS, HLS }

/**
 * Everything the user can configure. Kept as one immutable snapshot so the UI can
 * observe a single object instead of a dozen flows.
 */
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.Dark,
    val useHardwareDecoding: Boolean = true,
    /** ExoPlayer buffer, in milliseconds. */
    val bufferSizeMs: Int = 1500,
    /** Use aggressive (TiViMate-style) buffers for fast zapping. */
    val lowLatencyMode: Boolean = false,
    /**
     * Tell the television how many frames per second the stream really has, so
     * it can match its refresh rate and interpolate the missing ones.
     */
    val matchDisplayFrameRate: Boolean = true,
    /**
     * Accept a TLS certificate the system does not trust. Many panels serve a
     * self-signed or expired one and are unreachable without this.
     */
    val trustUnknownCertificates: Boolean = false,
    /** Empty means "use the app default". */
    val userAgent: String = "",
    val outputFormat: OutputFormat = OutputFormat.TS,
    val autoRefreshEnabled: Boolean = true,
    /** Run playlist/EPG syncs only on unmetered networks (Wi-Fi). */
    val syncOnWifiOnly: Boolean = false,
    val refreshIntervalHours: Int = 6,
    val epgSyncEnabled: Boolean = true,
    /** How many days of guide to keep from each sync. */
    val epgDaysToKeep: Int = 3,
    val keepEpgHistoryHours: Int = 12,
    /** Preferred audio track language; empty means "follow the device". */
    val preferredAudioLanguage: String = "",
    /** Last playlist the user was watching, restored on start. */
    val lastPlaylistId: Long? = null,
    /** Active user profile. Null means "use the default profile". */
    val activeProfileId: Long? = null,
    /** Four-digit parental PIN, or null when unset. */
    val parentalPin: String? = null,
    /** Last multiview layout id (see MultiviewLayout). */
    val multiviewLayout: String = "2x2",
    /** Comma-separated stream ids of the last multiview, in tile order. */
    val multiviewChannels: String = "",
    /**
     * Cap floating windows to 480p. Off by default: a Shield decodes several
     * HD windows fine; a weak box can turn it on to save decoders and data.
     */
    val floatingSdCap: Boolean = false,
)
