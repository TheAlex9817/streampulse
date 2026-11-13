package com.iptvplayer.core.data.prefs

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Remembers the corner and size of a floating window per channel, not per
 * slot: promoting or closing a window must not move another channel's card.
 */
@Singleton
class FloatingPrefs @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("floating_windows", Context.MODE_PRIVATE)

    fun corner(key: String): Int = prefs.getInt("corner_$key", 1).coerceIn(0, 3)

    fun widthFraction(key: String): Float =
        prefs.getFloat("width_$key", 0.32f).coerceIn(MIN_FRACTION, MAX_FRACTION)

    fun setCorner(key: String, corner: Int) {
        prefs.edit().putInt("corner_$key", corner.coerceIn(0, 3)).apply()
    }

    fun setWidthFraction(key: String, fraction: Float) {
        prefs.edit().putFloat("width_$key", fraction.coerceIn(MIN_FRACTION, MAX_FRACTION)).apply()
    }

    companion object {
        const val MIN_FRACTION = 0.18f
        const val MAX_FRACTION = 0.52f
        /** S / M / L presets, as a fraction of the screen width. */
        val PRESETS = floatArrayOf(0.22f, 0.32f, 0.44f)
        val PRESET_NAMES = arrayOf("Small", "Medium", "Large")
    }
}
