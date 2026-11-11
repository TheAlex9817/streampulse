package com.iptvplayer.core.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.isUnspecified
import androidx.compose.ui.unit.sp

/** Base typography (phones). Tuned for a streaming app: tighter tracking on
 *  large titles, clearer weight hierarchy, comfortable line height on body. */
private val BaseTypography = Typography(
    displayLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 57.sp,
        lineHeight = 64.sp,
        letterSpacing = (-0.5).sp,
    ),
    displayMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 45.sp,
        lineHeight = 52.sp,
        letterSpacing = (-0.25).sp,
    ),
    displaySmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = 0.sp,
    ),
    headlineLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = 0.sp,
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        letterSpacing = 0.sp,
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = 0.sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.1.sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.2.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.2.sp,
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.3.sp,
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.3.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp,
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp,
    ),
)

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