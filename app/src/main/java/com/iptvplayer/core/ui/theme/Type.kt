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

internal val TvTypography: Typography = BaseTypography.scaledBy(1.22f)
