package com.iptvplayer.core.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.iptvplayer.core.data.prefs.AccentColor
import com.iptvplayer.core.data.prefs.ThemeMode
import com.iptvplayer.core.ui.ProvideWindowWidth

/** True when running on a television (set once at the activity root). */
val LocalIsTv = staticCompositionLocalOf { false }

// "On" colours for the dark scheme. Declared before the schemes on purpose:
// top-level properties initialise in file order.
private val OnPrimaryDark = Color(0xFF00243D)
private val OnSecondaryDark = Color(0xFF3A2400)
private val OnTertiaryDark = Color(0xFF241A47)
private val OnErrorDark = Color(0xFF3A0A0A)
private val OnPrimaryContainerLight = Color(0xFF06253C)
private val ErrorLight = Color(0xFFB3261E)

private val DarkScheme = darkColorScheme(
    primary = Palette.Azure,
    onPrimary = OnPrimaryDark,
    primaryContainer = Palette.AzureDeep,
    onPrimaryContainer = Palette.AzureSoft,
    secondary = Palette.Amber,
    onSecondary = OnSecondaryDark,
    secondaryContainer = Palette.AmberDeep,
    onSecondaryContainer = Palette.Amber,
    tertiary = Palette.Violet,
    onTertiary = OnTertiaryDark,
    tertiaryContainer = Palette.VioletDeep,
    onTertiaryContainer = Palette.Violet,
    error = Palette.Live,
    onError = OnErrorDark,
    errorContainer = Palette.LiveDeep,
    onErrorContainer = Palette.Live,
    background = Palette.Night,
    onBackground = Palette.TextPrimary,
    surface = Palette.NightSoft,
    onSurface = Palette.TextPrimary,
    surfaceVariant = Palette.Slate,
    onSurfaceVariant = Palette.TextSecondary,
    outline = Palette.Outline,
    outlineVariant = Palette.OutlineSoft,
    inverseSurface = Palette.TextPrimary,
    inverseOnSurface = Palette.Night,
    surfaceTint = Palette.Azure,
    surfaceContainerLowest = Palette.Ink,
    surfaceContainerLow = Palette.Night,
    surfaceContainer = Palette.NightSoft,
    surfaceContainerHigh = Palette.Slate,
    surfaceContainerHighest = Palette.SlateHigh,
    scrim = Palette.Ink,
)

private val LightScheme = lightColorScheme(
    primary = Palette.AzureOnLight,
    onPrimary = Palette.PaperSoft,
    primaryContainer = Palette.AzureSoft,
    onPrimaryContainer = OnPrimaryContainerLight,
    secondary = Palette.Amber,
    onSecondary = OnSecondaryDark,
    secondaryContainer = Palette.Amber.copy(alpha = 0.28f),
    onSecondaryContainer = Palette.AmberDeep,
    tertiary = Palette.VioletDeep,
    onTertiary = Palette.PaperSoft,
    error = ErrorLight,
    onError = Palette.PaperSoft,
    background = Palette.Paper,
    onBackground = Palette.InkText,
    surface = Palette.PaperSoft,
    onSurface = Palette.InkText,
    surfaceVariant = Palette.PaperSlate,
    onSurfaceVariant = Palette.InkSecondary,
    outline = Palette.OutlineLight,
    outlineVariant = Palette.PaperSlate,
    surfaceContainerLowest = Palette.PaperSoft,
    surfaceContainerLow = Palette.Paper,
    surfaceContainer = Palette.PaperSlate,
    surfaceContainerHigh = Palette.PaperSlate,
    surfaceContainerHighest = Palette.PaperSlate,
)

/** One radius scale for the whole app: cards, sheets and chips share it. */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * Repaints the scheme with the viewer's accents. Containers are derived from
 * the surface so a bright accent does not flood whole cards; the text on each
 * new colour is chosen by luminance, not hardcoded.
 */
private fun ColorScheme.withAccents(primary: Color, secondary: Color): ColorScheme {
    val primaryContainer = AccentColors.container(surface, primary)
    val secondaryContainer = AccentColors.container(surface, secondary)
    return copy(
        primary = primary,
        onPrimary = AccentColors.onColor(primary),
        primaryContainer = primaryContainer,
        onPrimaryContainer = AccentColors.onColor(primaryContainer),
        inversePrimary = primary,
        surfaceTint = primary,
        secondary = secondary,
        onSecondary = AccentColors.onColor(secondary),
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = AccentColors.onColor(secondaryContainer),
    )
}

@Composable
fun IptvTheme(
    themeMode: ThemeMode = ThemeMode.Dark,
    primaryAccent: AccentColor = AccentColor.Azure,
    secondaryAccent: AccentColor = AccentColor.Amber,
    isTv: Boolean = LocalIsTv.current,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.System -> isSystemInDarkTheme()
    }
    // The system bars are transparent (edge to edge), so their icons have to
    // follow the app theme instead of the system one.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    val primary = AccentColors.color(primaryAccent, dark)
    val secondary = AccentColors.color(secondaryAccent, dark)
    val scheme = (if (dark) DarkScheme else LightScheme).withAccents(primary, secondary)
    CompositionLocalProvider(
        LocalIsTv provides isTv,
        LocalExtraColors provides if (dark) ExtraColors.dark(primary) else ExtraColors.light(primary),
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = if (isTv) TvTypography else PhoneTypography,
            shapes = AppShapes,
        ) {
            // The width class is published here so every screen reads the same
            // answer instead of measuring the window on its own.
            ProvideWindowWidth(content)
        }
    }
}
/**
 * Colours Material3 does not cover but the app needs: live indicators, recording
 * state, EPG progress bars.
 */
data class ExtraColors(
    val live: Color,
    val recording: Color,
    val success: Color,
    val progressTrack: Color,
    val progressFill: Color,
    val onSurfaceDim: Color,
) {
    companion object {
        fun dark(primary: Color = Palette.Azure) = ExtraColors(
            live = Palette.Live,
            recording = Palette.Live,
            success = Palette.Green,
            progressTrack = Palette.Slate,
            progressFill = primary,
            onSurfaceDim = Palette.TextSecondary,
        )

        fun light(primary: Color = Palette.AzureOnLight) = ExtraColors(
            live = ErrorLight,
            recording = ErrorLight,
            success = Palette.GreenDeep,
            progressTrack = Palette.PaperSlate,
            progressFill = primary,
            onSurfaceDim = Palette.InkSecondary,
        )
    }
}

val LocalExtraColors = staticCompositionLocalOf { ExtraColors.dark() }
