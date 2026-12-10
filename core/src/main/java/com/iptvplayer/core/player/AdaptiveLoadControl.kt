@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package com.iptvplayer.core.player

import androidx.media3.common.Timeline
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator

/**
 * How much extra buffer to demand after rebuffering.
 *
 * A fixed buffer either rebuffers on a flaky network or adds latency on a good
 * one. This keeps the configured size as a floor and grows the restart
 * threshold after each rebuffer, so a struggling stream waits a little longer
 * instead of looping between play and stall. Pure, so it is testable.
 */
object AdaptiveBufferPolicy {

    /** Each rebuffer asks for two more seconds... */
    const val STEP_US = 2_000_000L

    /** ...up to ten, past which waiting more only adds latency. */
    const val MAX_EXTRA_US = 10_000_000L

    fun extraUs(rebuffers: Int): Long =
        (rebuffers.coerceAtLeast(0) * STEP_US).coerceAtMost(MAX_EXTRA_US)

    fun shouldStart(bufferedUs: Long, playbackUs: Long, rebuffers: Int): Boolean =
        bufferedUs >= playbackUs + extraUs(rebuffers)
}

/**
 * Wraps the configured [LoadControl] and only ever asks for *more* buffer
 * before restarting after a rebuffer: the base decision is kept, so live
 * start-up behaviour does not change.
 *
 * Media3 1.11 made every [LoadControl] member a default that throws "not
 * implemented", and Kotlin delegation does not forward default methods, so
 * each one is forwarded by hand. Skipping any of them crashes the player
 * thread on the first build, stop or release.
 */
class AdaptiveLoadControl(
    private val delegate: LoadControl,
    private val playbackMs: Int,
    private val rebufferMs: Int,
    /** The back buffer the delegate was configured with, in microseconds. */
    private val backBufferUs: Long,
) : LoadControl {

    private var rebuffers = 0

    override fun getAllocator(playerId: PlayerId): Allocator = delegate.getAllocator(playerId)

    override fun onPrepared(playerId: PlayerId) = delegate.onPrepared(playerId)

    override fun onPrepared() = delegate.onPrepared()

    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<ExoTrackSelection?>,
    ) = delegate.onTracksSelected(parameters, trackGroups, trackSelections)

    override fun onTracksSelected(
        playerId: PlayerId,
        timeline: Timeline,
        mediaPeriodId: MediaSource.MediaPeriodId,
        renderers: Array<Renderer>,
        trackGroups: TrackGroupArray,
        trackSelections: Array<ExoTrackSelection?>,
    ) = delegate.onTracksSelected(playerId, timeline, mediaPeriodId, renderers, trackGroups, trackSelections)

    override fun onTracksSelected(
        timeline: Timeline,
        mediaPeriodId: MediaSource.MediaPeriodId,
        renderers: Array<Renderer>,
        trackGroups: TrackGroupArray,
        trackSelections: Array<ExoTrackSelection?>,
    ) = delegate.onTracksSelected(timeline, mediaPeriodId, renderers, trackGroups, trackSelections)

    override fun onTracksSelected(
        renderers: Array<Renderer>,
        trackGroups: TrackGroupArray,
        trackSelections: Array<ExoTrackSelection?>,
    ) = delegate.onTracksSelected(renderers, trackGroups, trackSelections)

    override fun onStopped(playerId: PlayerId) = delegate.onStopped(playerId)

    override fun onStopped() = delegate.onStopped()

    override fun onReleased(playerId: PlayerId) = delegate.onReleased(playerId)

    override fun onReleased() = delegate.onReleased()

    override fun getBackBufferDurationUs(playerId: PlayerId): Long =
        delegate.getBackBufferDurationUs(playerId)

    override fun getBackBufferDurationUs(): Long = backBufferUs

    override fun retainBackBufferFromKeyframe(playerId: PlayerId): Boolean =
        delegate.retainBackBufferFromKeyframe(playerId)

    override fun retainBackBufferFromKeyframe(): Boolean = false

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean =
        delegate.shouldContinueLoading(parameters)

    override fun shouldContinueLoading(
        bufferedDurationUs: Long,
        bitrate: Long,
        playbackSpeed: Float,
    ): Boolean = delegate.shouldContinueLoading(bufferedDurationUs, bitrate, playbackSpeed)

    override fun shouldContinuePreloading(
        playerId: PlayerId,
        timeline: Timeline,
        mediaPeriodId: MediaSource.MediaPeriodId,
        bufferedDurationUs: Long,
    ): Boolean = delegate.shouldContinuePreloading(playerId, timeline, mediaPeriodId, bufferedDurationUs)

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        if (parameters.rebuffering) rebuffers = (rebuffers + 1).coerceAtMost(5)
        if (!delegate.shouldStartPlayback(parameters)) return false
        val floorUs = (if (parameters.rebuffering) rebufferMs else playbackMs) * 1_000L
        return AdaptiveBufferPolicy.shouldStart(parameters.bufferedDurationUs, floorUs, rebuffers)
    }

    override fun shouldStartPlayback(
        timeline: Timeline,
        mediaPeriodId: MediaSource.MediaPeriodId,
        bufferedDurationUs: Long,
        playbackSpeed: Float,
        rebuffering: Boolean,
        targetLiveOffsetUs: Long,
    ): Boolean = delegate.shouldStartPlayback(
        timeline,
        mediaPeriodId,
        bufferedDurationUs,
        playbackSpeed,
        rebuffering,
        targetLiveOffsetUs,
    )

    override fun shouldStartPlayback(
        bufferedDurationUs: Long,
        playbackSpeed: Float,
        rebuffering: Boolean,
        targetLiveOffsetUs: Long,
    ): Boolean = delegate.shouldStartPlayback(
        bufferedDurationUs,
        playbackSpeed,
        rebuffering,
        targetLiveOffsetUs,
    )
}
