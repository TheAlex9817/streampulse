package com.iptvplayer.core.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.isUnspecified
import androidx.compose.ui.unit.sp
import com.iptvplayer.core.R

/**
 * Three faces, three jobs, taken from the design system:
 * - Space Grotesk headlines: geometric, slightly condensed, reads from a sofa.
 * - Instrument Sans everything else: neutral and dense at small sizes.
 * - Space Mono for measurements (bitrates, times, channel numbers) so digits
 *   line up in a column and never shift while the numbers change.
 */
@OptIn(ExperimentalTextApi::class)
private fun variable(resId: Int, weight: Int): Font = Font(
    resId = resId,
    weight = FontWeight(weight),
    style = FontStyle.Normal,
    // The shipped files are variable fonts: the axis is what selects the weight,
    // otherwise every request would render at the file's default instance.
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

internal val SpaceGrotesk = FontFamily(
    variable(R.font.space_grotesk, 500),
    variable(R.font.space_grotesk, 600),
    variable(R.font.space_grotesk, 700),
)

internal val InstrumentSans = FontFamily(
    variable(R.font.instrument_sans, 400),
    variable(R.font.instrument_sans, 500),
    variable(R.font.instrument_sans, 600),
)

internal val SpaceMono = FontFamily(
    Font(R.font.space_mono_regular, FontWeight.Normal),
    Font(R.font.space_mono_bold, FontWeight.Bold),
)

/**
 * The design's mono styles. They sit outside Material's [Typography] because no
 * Material role is monospaced; call sites ask for them with [monoStyle].
 */
object AppType {
    val Mono = TextStyle(
        fontFamily = SpaceMono,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.sp,
    )
    val MonoSmall = TextStyle(
        fontFamily = SpaceMono,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
    )
}

/** Mono telemetry at the size the current screen needs (TV scales its type). */
@Composable
fun monoStyle(small: Boolean = false): TextStyle {
    val base = if (small) AppType.MonoSmall else AppType.Mono
    if (!LocalIsTv.current) return base
    return base.copy(
        fontSize = base.fontSize * 1.15f,
        lineHeight = base.lineHeight * 1.15f,
    )
}

private val BaseTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = SpaceGrotesk,
        fontWeight = FontWeight.Bold,
        fontSize = 40.sp,
        lineHeight = 46.sp,
        letterSpacing = (-0.5).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = SpaceGrotesk,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.4).sp,
    ),
    displaySmall = TextStyle(
        fontFamily = SpaceGrotesk,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.25).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = SpaceGrotesk,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.25).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = SpaceGrotesk,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.1).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = SpaceGrotesk,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = SpaceGrotesk,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = SpaceGrotesk,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = InstrumentSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = InstrumentSans,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = InstrumentSans,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = InstrumentSans,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = InstrumentSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = InstrumentSans,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = InstrumentSans,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.3.sp,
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
 * Television scale: 1.2x keeps the legibility at living-room distance and still
 * fits enough rows on a 540 dp tall screen to scan a channel list.
 */
internal val TvTypography: Typography = BaseTypography.scaledBy(1.2f)
