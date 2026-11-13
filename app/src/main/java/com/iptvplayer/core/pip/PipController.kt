package com.iptvplayer.core.pip

import android.util.Rational
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt
import javax.inject.Inject
import javax.inject.Singleton

/** True while the activity is in Picture-in-Picture; the chrome hides itself. */
val LocalIsInPip = staticCompositionLocalOf { false }

data class PipState(
    val isPlaying: Boolean = false,
    val inPip: Boolean = false,
    /** Aspect ratio of the current video, clamped to what the system accepts. */
    val aspectRatio: Rational = Rational(16, 9),
)

/**
 * Single source of truth for PiP.
 *
 * The player publishes whether it is playing and the video dimensions; the
 * activity reads them to build [android.app.PictureInPictureParams]. Keeping it
 * in a singleton avoids passing an Activity into the Compose player just to
 * call `setPictureInPictureParams`.
 */
@Singleton
class PipController @Inject constructor() {

    private val _state = MutableStateFlow(PipState())
    val state: StateFlow<PipState> = _state.asStateFlow()

    fun updatePlayback(isPlaying: Boolean, videoWidth: Int, videoHeight: Int) {
        _state.update { current ->
            current.copy(
                isPlaying = isPlaying,
                aspectRatio = if (videoWidth > 0 && videoHeight > 0) {
                    aspectFor(videoWidth, videoHeight)
                } else {
                    current.aspectRatio
                },
            )
        }
    }

    fun clearPlayback() {
        _state.update { it.copy(isPlaying = false) }
    }

    fun setInPip(value: Boolean) {
        _state.update { it.copy(inPip = value) }
    }

    companion object {
        /** The platform rejects ratios outside roughly 0.42..2.39. */
        fun aspectFor(width: Int, height: Int): Rational {
            val (numerator, denominator) = aspectFraction(width, height)
            return Rational(numerator, denominator)
        }

        /** Numerator/denominator pair; kept separate so a JVM test can read it. */
        internal fun aspectFraction(width: Int, height: Int): Pair<Int, Int> {
            if (width <= 0 || height <= 0) return 16 to 9
            val ratio = (width.toFloat() / height).coerceIn(0.42f, 2.39f)
            val denominator = 1000
            val numerator = (ratio * denominator).roundToInt()
            val divisor = gcd(numerator, denominator)
            return (numerator / divisor) to (denominator / divisor)
        }

        private fun gcd(a: Int, b: Int): Int {
            var x = a
            var y = b
            while (y != 0) {
                val t = x % y
                x = y
                y = t
            }
            return x.coerceAtLeast(1)
        }
    }
}
