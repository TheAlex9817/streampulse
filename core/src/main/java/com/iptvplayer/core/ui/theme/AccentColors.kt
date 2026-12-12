package com.iptvplayer.core.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.iptvplayer.core.data.prefs.AccentColor

/**
 * The accents the viewer can pick, and the two derived colours the rest of the
 * app needs: what reads on top of the accent, and the container tint.
 *
 * [AccentColor.Emerald] is the design system's own accent and the default: it is
 * what the focus ring, the progress bars and the selected shell tab use. The
 * rest are the alternatives that were already shipped, so a viewer who chose one
 * keeps it.
 *
 * Kept as pure functions so the contrast rule can be tested without a screen.
 */
object AccentColors {

    fun color(accent: AccentColor, dark: Boolean): Color = when (accent) {
        AccentColor.Emerald -> if (dark) Color(0xFF4EDEA3) else Color(0xFF1B7F5C)
        AccentColor.Azure -> if (dark) Color(0xFF0A84FF) else Color(0xFF0A63A8)
        AccentColor.Teal -> if (dark) Color(0xFF2DD4BF) else Color(0xFF0F766E)
        AccentColor.Mint -> if (dark) Color(0xFF6BD39A) else Color(0xFF157347)
        AccentColor.Amber -> if (dark) Color(0xFFFFB95F) else Color(0xFF9A5B00)
        AccentColor.Orange -> if (dark) Color(0xFFFF8A3D) else Color(0xFFB44600)
        AccentColor.Rose -> if (dark) Color(0xFFFF6B9A) else Color(0xFFB01E56)
        AccentColor.Red -> if (dark) Color(0xFFFF5A5A) else Color(0xFFB3261E)
        AccentColor.Violet -> if (dark) Color(0xFFA78BFA) else Color(0xFF5B3FBF)
        AccentColor.Sand -> if (dark) Color(0xFFE7D3A8) else Color(0xFF7A6234)
        AccentColor.Mono -> if (dark) Color(0xFFFFFFFF) else Color(0xFF1A1A1A)
    }

    /** Black or white, whichever reads on [background]. */
    fun onColor(background: Color): Color {
        val luminance = 0.2126f * background.red +
            0.7152f * background.green +
            0.0722f * background.blue
        return if (luminance > 0.55f) Color(0xFF10151C) else Color.White
    }

    /** The calm tint behind content that uses [accent]: surface first, accent last. */
    fun container(surface: Color, accent: Color): Color = lerp(surface, accent, 0.24f)
}
