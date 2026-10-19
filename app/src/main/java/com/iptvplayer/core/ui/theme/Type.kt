package com.iptvplayer.core.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.isUnspecified

/** Base typography (phones). */
private val BaseTypography = Typography()

/**
 * Scales a whole typography set. TV uses a factor > 1 because viewing distance is
 * much greater: 14sp on a phone is roughly equivalent to 20sp in a living room.
 */
internal fun Typography.scaledBy(scale: Float): Typography {
    fun TextStyle.up() = copy(
        fontSize = if (fontSize.isUnspecified) fontSize else fontSize * scale,
        lineHeight = if (lineHeight.isUnspecified) lineHeight else lineHeight * scale,
    )
    return copy(
        displayLarge = displayLarge.up(),
        displayMedium = displayMedium.up(),
        displaySmall = displaySmall.up(),
        headlineLarge = headlineLarge.up(),
        headlineMedium = headlineMedium.up(),
        headlineSmall = headlineSmall.up(),
        titleLarge = titleLarge.up(),
        titleMedium = titleMedium.up(),
        titleSmall = titleSmall.up(),
        bodyLarge = bodyLarge.up(),
        bodyMedium = bodyMedium.up(),
        bodySmall = bodySmall.up(),
        labelLarge = labelLarge.up(),
        labelMedium = labelMedium.up(),
        labelSmall = labelSmall.up(),
    )
}

internal val PhoneTypography: Typography = BaseTypography

/**
 * Television scale.
 *
 * The distance to a television is real, so the type is bigger than on a phone.
 * At 1.3x the lists were overfed: a category rail item wrapped over two lines
 * and only six channels fitted on the screen. 1.2x keeps the legibility and
 * gives the rows back their density.
 */
internal val TvTypography: Typography = BaseTypography.scaledBy(1.2f)
