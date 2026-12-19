package com.iptvplayer.core.data.prefs

import com.iptvplayer.core.common.RecordingStorage
import com.iptvplayer.core.common.ScreenBrightness
import com.iptvplayer.core.common.SubtitleColor
import com.iptvplayer.core.common.SubtitleEdge

enum class ThemeMode { Dark, Light, System }

/**
 * Accent colours the viewer can pick for the app chrome. TV-first values: each
 * one has to stay legible over near-black surfaces and read from the sofa.
 */
enum class AccentColor { Emerald, Azure, Teal, Mint, Amber, Orange, Rose, Red, Violet, Sand, Mono }

/** Live stream container asked from an Xtream panel. */
enum class OutputFormat { TS, HLS }

/** Where the client-side timeshift ring keeps what it has already received. */
enum class TimeshiftStorage { Disk, Ram }

/** What the arrow keys do while watching with the overlay hidden. */
enum class ArrowAction { Zap, Seek }

/** Which engine plays the stream. */
enum class PlaybackEngine { Media3, External }

/** Colour character applied on top of the optional sharpening pass. */
enum class ImagePreset { Standard, Sports, Vivid, Soft }

/**
 * Everything the user can configure. Kept as one immutable snapshot so the UI can
 * observe a single object instead of a dozen flows.
 */
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.Dark,
    /** Optional TMDB key the viewer enters to fetch missing series artwork. */
    val tmdbApiKey: String = "",
    /** Let other devices on the LAN control what this one plays. Off by default. */
    val remoteControlEnabled: Boolean = false,
    /**
     * The PIN the controller must send. Local to the device and deliberately not
     * part of a backup: a PIN in a file is a PIN in someone's downloads folder.
     */
    val remoteControlPin: String = "",
    /**
     * Stable identity of this install on the network. Peers deduplicate by it,
     * so a device that re-registers does not appear twice.
     */
    val remoteControlDeviceId: String = "",
    /** Colour of buttons, focus borders and the selected dock item. */
    val primaryAccent: AccentColor = AccentColor.Emerald,
    /** Second colour: programme times, badges and secondary highlights. */
    val secondaryAccent: AccentColor = AccentColor.Amber,
    val useHardwareDecoding: Boolean = true,
    /** ExoPlayer buffer, in milliseconds. */
    val bufferSizeMs: Int = 1500,
    /**
     * Memory reserved so a live channel can be rewound, in megabytes.
     *
     * Media3 keeps it as a back buffer; the allocator's byte budget is what
     * really bounds it, and the duration asks for more than the budget can hold
     * so the megabytes are the knob the viewer chose. 0 disables rewinding.
     */
    val liveRewindMb: Int = 64,
    /**
     * Client-side timeshift: keep what has been received so a live channel can
     * be rewound. Off by default because the local ring caused playback failures
     * on some devices; it stays available as an opt-in from Settings > Playback.
     */
    val timeshiftEnabled: Boolean = false,
    /** Disk survives a channel change; RAM is faster and disappears with it. */
    val timeshiftStorage: TimeshiftStorage = TimeshiftStorage.Disk,
    /** Budget of the ring, in megabytes. */
    val timeshiftMb: Int = 256,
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
    /** Show subtitles when the stream carries them. */
    val subtitlesEnabled: Boolean = false,
    /** Subtitle text scale: 1 is the normal size. */
    val subtitleTextScale: Float = 1f,
    val subtitleColor: SubtitleColor = SubtitleColor.White,
    val subtitleEdge: SubtitleEdge = SubtitleEdge.Outline,
    /** Forced screen brightness, or System to leave it alone. */
    val screenBrightness: ScreenBrightness = ScreenBrightness.System,
    /** Warm overlay for watching in the dark. */
    val nightMode: Boolean = false,
    /** Text scale of the guide grid: 1 is the normal size. */
    val guideTextScale: Float = 1f,
    /** Ask for the parental PIN before opening Settings. */
    val lockSettings: Boolean = false,
    /** Reopen the last live channel when the app starts. */
    val resumeLastChannel: Boolean = false,
    /** Last live channel played, for [resumeLastChannel]. */
    val lastChannelId: Long? = null,
    /** Audio delay in milliseconds applied to newly created players (lip-sync). */
    val audioDelayMs: Int = 0,
    /** Keep audio playing when the screen turns off (radio, music). */
    val backgroundAudio: Boolean = false,
    /** Arrows zap channels or seek, while watching with the overlay hidden. */
    val arrowAction: ArrowAction = ArrowAction.Zap,
    /** Media3 is the built-in engine; External hands the stream to another app. */
    val playbackEngine: PlaybackEngine = PlaybackEngine.Media3,
    /**
     * Hand the stream to the hardware tunneled pipeline. Smoother on TV SoCs
     * and often the only path that deinterlaces, but rigid: SurfaceView only,
     * and it needs both audio and video.
     */
    val tunneledPlayback: Boolean = false,
    /** Force a display mode switch for refresh matching (may interrupt briefly). */
    val forceDisplayMode: Boolean = false,
    /** Lanczos upscaling of SD/HD sources to the output size. */
    val videoSharpening: Boolean = false,
    /** Colour preset applied to the picture; Standard leaves it untouched. */
    val imagePreset: ImagePreset = ImagePreset.Standard,
    /** Target distance behind the live edge, in ms; 0 keeps the player default. */
    val liveTargetOffsetMs: Int = 0,
    /** Where manual and scheduled recordings are stored. */
    val recordingStorage: RecordingStorage = RecordingStorage.INTERNAL,
    /**
     * Cap floating windows to 480p. Off by default: a Shield decodes several
     * HD windows fine; a weak box can turn it on to save decoders and data.
     */
    val floatingSdCap: Boolean = false,
    /**
     * Custom remote button mappings. All Default keeps every built-in key
     * exactly as it was; only configured presses change behaviour.
     */
    val remoteButtons: RemoteButtonMappings = RemoteButtonMappings.Default,
    /**
     * Even out loudness between live channels. Off by default; it only runs on
     * live TV and only on PCM audio the sink can read.
     */
    val liveVolumeLeveling: Boolean = false,
    /** Bring speech forward on live channels. Off by default; live TV only. */
    val liveDialogueEnhancement: Boolean = false,
)
