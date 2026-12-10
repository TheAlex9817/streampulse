package com.iptvplayer.core.common

/** Screen brightness the viewer can force, or leave to the system. */
enum class ScreenBrightness { System, Low, Medium, High }

/**
 * Brightness and night-mode values that do not need an Android runtime, so
 * they can be tested on the JVM.
 */
object DisplayPreferences {

    /** The window value that means "leave it to the system". */
    const val SYSTEM_BRIGHTNESS = -1f

    fun windowBrightness(option: ScreenBrightness): Float = when (option) {
        ScreenBrightness.System -> SYSTEM_BRIGHTNESS
        ScreenBrightness.Low -> 0.3f
        ScreenBrightness.Medium -> 0.6f
        ScreenBrightness.High -> 1f
    }

    /**
     * Warm translucent layer for night mode: amber, low alpha so the picture
     * stays readable. ARGB, opaque-free.
     */
    fun nightOverlayArgb(): Long = 0x26FFB454
}
