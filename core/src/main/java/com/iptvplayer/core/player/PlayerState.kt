package com.iptvplayer.core.player

import androidx.media3.common.PlaybackException

/** Resize modes offered in the player overlay, mirroring AspectRatioFrameLayout. */
enum class AspectRatioMode(val resizeMode: Int) {
    Fit(androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT),
    Stretch(androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL),
    Zoom(androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM);

    fun next(): AspectRatioMode = entries[(ordinal + 1) % entries.size]
}

sealed interface PlaybackStatus {
    data object Idle : PlaybackStatus
    data object Buffering : PlaybackStatus
    data object Playing : PlaybackStatus
    data object Paused : PlaybackStatus
    data object Ended : PlaybackStatus
    data class Failed(val message: String) : PlaybackStatus
}

/** One selectable audio or subtitle track, described the way a viewer reads it. */
data class TrackChoice(
    val language: String,
    val label: String,
    /** Track group id, used to build an explicit selection override. */
    val groupId: String? = null,
    /** Index of the track inside its group. */
    val trackIndex: Int = 0,
) {
    val display: String
        get() = when {
            label.isBlank() -> language
            label.equals(language, ignoreCase = true) -> language
            else -> "$label ($language)"
        }
}

data class PlayerState(
    val status: PlaybackStatus = PlaybackStatus.Idle,
    val isLive: Boolean = true,
    /** False for a live stream with no DVR window: nothing to rewind into. */
    val seekable: Boolean = false,
    /** Length of the local timeshift window, 0 when playing the upstream directly. */
    val timeshiftEdgeMs: Long = 0,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val attempt: Int = 0,
    val error: PlaybackException? = null,
    val isCasting: Boolean = false,
    /** What the player negotiated with the stream: resolution, codecs, bitrate. */
    val info: StreamInfo = StreamInfo(),
    /** Audio and subtitle tracks the stream really carries. */
    val audioTracks: List<TrackChoice> = emptyList(),
    val textTracks: List<TrackChoice> = emptyList(),
    /** Frames the display never got, for judging stutter. */
    val droppedFrames: Int = 0,
    /** The video decoder the platform picked (hardware or software). */
    val decoderName: String? = null,
    /**
     * Whether the frame rate of the stream is told to the television. With it
     * off, the television keeps its own refresh mode and the motion judders.
     */
    val matchDisplayFrameRate: Boolean = true,
) {
    val isPlaying: Boolean get() = status == PlaybackStatus.Playing
    val isBusy: Boolean get() = status == PlaybackStatus.Buffering
    val hasError: Boolean get() = status is PlaybackStatus.Failed
}
