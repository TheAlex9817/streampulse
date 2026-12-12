package com.iptvplayer.core.ui.theme

import android.app.Activity
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.iptvplayer.core.data.prefs.AccentColor
import com.iptvplayer.core.data.prefs.ThemeMode
import com.iptvplayer.core.ui.ProvideWindowWidth

/** True when running on a television (set once at the activity root). */
val LocalIsTv = staticCompositionLocalOf { false }

/**
 * A television has no pointer: what it needs from a press is nothing.
 *
 * Compose draws the Material state layer inside the bounds of the clickable node,
 * which on a pill or a rounded card shows up as a rectangle over the rounded
 * shape. On TV the focus ring and the lift already say where the viewer is, so
 * the layer is replaced by a no-op; phones keep the ripple.
 */
private object NoIndication : IndicationNodeFactory {
    // One node per clickable: a shared node would be delegated twice and Compose
    // throws "Cannot delegate to an already delegated node" on the first focus.
    override fun create(interactionSource: InteractionSource): DelegatableNode = NoIndicationNode()

    override fun hashCode(): Int = "NoIndication".hashCode()

    override fun equals(other: Any?): Boolean = other === this
}

private class NoIndicationNode : Modifier.Node(), DrawModifierNode {
    override fun ContentDrawScope.draw() {
        drawContent()
    }
}

private val DarkScheme = darkColorScheme(
    primary = Palette.Emerald,
    onPrimary = Palette.EmeraldOn,
    primaryContainer = Palette.EmeraldContainer,
    onPrimaryContainer = Palette.EmeraldOnContainer,
    inversePrimary = Palette.EmeraldDeep,
    secondary = Palette.Amber,
    onSecondary = Palette.AmberOn,
    secondaryContainer = Palette.AmberContainer,
    onSecondaryContainer = Palette.AmberOnContainer,
    tertiary = Palette.Coral,
    onTertiary = Palette.CoralOn,
    tertiaryContainer = Palette.CoralContainer,
    onTertiaryContainer = Palette.CoralOnContainer,
    error = Palette.Coral,
    onError = Palette.CoralOn,
    errorContainer = Palette.ErrorSoft,
    onErrorContainer = Palette.ErrorOnSoft,
    background = Palette.Night,
    onBackground = Palette.OnSurface,
    surface = Palette.Night,
    onSurface = Palette.OnSurface,
    surfaceVariant = Palette.SurfaceVariant,
    onSurfaceVariant = Palette.OnSurfaceVariant,
    outline = Palette.Outline,
    outlineVariant = Palette.OutlineVariant,
    inverseSurface = Palette.InverseSurface,
    inverseOnSurface = Palette.InverseOnSurface,
    surfaceTint = Palette.Emerald,
    surfaceBright = Palette.SurfaceBright,
    surfaceDim = Palette.Night,
    surfaceContainerLowest = Palette.SurfaceLowest,
    surfaceContainerLow = Palette.SurfaceLow,
    surfaceContainer = Palette.SurfaceContainer,
    surfaceContainerHigh = Palette.SurfaceHigh,
    surfaceContainerHighest = Palette.SurfaceHighest,
    scrim = Palette.Black,
)

/**
 * Light theme for phones. The design system only ships a dark scale, so the light
 * one keeps the same tonal logic over green-tinted paper instead of inventing a
 * second identity: dark green ink, emerald focus, amber live.
 */
private val LightScheme = lightColorScheme(
    primary = Palette.EmeraldOnLight,
    onPrimary = Palette.PaperSoft,
    primaryContainer = Color(0xFFB9F0D6),
    onPrimaryContainer = Color(0xFF00281A),
    inversePrimary = Palette.Emerald,
    secondary = Palette.AmberOnLight,
    onSecondary = Palette.PaperSoft,
    secondaryContainer = Color(0xFFFFE0B8),
    onSecondaryContainer = Palette.AmberOn,
    tertiary = Palette.CoralOnLight,
    onTertiary = Palette.PaperSoft,
    tertiaryContainer = Color(0xFFFFDAD6),
    onTertiaryContainer = Palette.CoralOn,
    error = Palette.CoralOnLight,
    onError = Palette.PaperSoft,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Palette.Paper,
    onBackground = Palette.InkText,
    surface = Palette.PaperSoft,
    onSurface = Palette.InkText,
    surfaceVariant = Palette.PaperSlate,
    onSurfaceVariant = Palette.InkSecondary,
    outline = Palette.OutlineLight,
    outlineVariant = Palette.PaperSlate,
    inverseSurface = Palette.InkText,
    inverseOnSurface = Palette.Paper,
    surfaceTint = Palette.EmeraldOnLight,
    surfaceBright = Palette.PaperSoft,
    surfaceDim = Palette.Paper,
    surfaceContainerLowest = Palette.PaperSoft,
    surfaceContainerLow = Palette.Paper,
    surfaceContainer = Palette.PaperSlate,
    surfaceContainerHigh = Palette.PaperSlate,
    surfaceContainerHighest = Color(0xFFD5DFD9),
    scrim = Palette.Black,
)

/** One radius scale for the whole app: 6 / 10 / 12 / 16 / 24 from the design. */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(AppRadius.Sm),
    small = RoundedCornerShape(AppRadius.Md),
    medium = RoundedCornerShape(AppRadius.Lg),
    large = RoundedCornerShape(AppRadius.Xl),
    extraLarge = RoundedCornerShape(AppRadius.Xxl),
)

/**
 * Repaints the scheme with the viewer's accents. Containers are derived from the
 * surface so a bright accent does not flood whole cards; the text on each new
 * colour is chosen by luminance, not hardcoded.
 */
private fun ColorScheme.withAccents(primary: Color, secondary: Color): ColorScheme {
    val primaryContainer = AccentColors.container(surfaceContainer, primary)
    val secondaryContainer = AccentColors.container(surfaceContainer, secondary)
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
    primaryAccent: AccentColor = AccentColor.Emerald,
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
    // The scheme and the extra colours depend only on these three values, and the
    // theme sits above every screen: without remember, any settings write rebuilt
    // them for the whole tree.
    val palette = remember(dark, primaryAccent, secondaryAccent) {
        val primary = AccentColors.color(primaryAccent, dark)
        val secondary = AccentColors.color(secondaryAccent, dark)
        val colors = (if (dark) DarkScheme else LightScheme).withAccents(primary, secondary)
        val extra = if (dark) ExtraColors.dark(primary) else ExtraColors.light(primary)
        colors to extra
    }
    val scheme = palette.first
    CompositionLocalProvider(
        LocalIsTv provides isTv,
        LocalExtraColors provides palette.second,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = if (isTv) TvTypography else PhoneTypography,
            shapes = AppShapes,
        ) {
            // MaterialTheme installs its own ripple, so the television override
            // has to sit inside it, not outside.
            val systemIndication = LocalIndication.current
            CompositionLocalProvider(
                LocalIndication provides if (isTv) NoIndication else systemIndication,
            ) {
                // The width class is published here so every screen reads the
                // same answer instead of measuring the window on its own.
                ProvideWindowWidth(content)
            }
        }
    }
}

/**
 * Colours Material3 does not cover but the app needs: live and audio badges,
 * recording state, progress fills and the track behind them.
 */
data class ExtraColors(
    /** "En directo" and "audio activo": amber, never red. */
    val live: Color,
    val recording: Color,
    val success: Color,
    val progressFill: Color,
    /** The soft veil of a HUD panel over video. */
    val hud: Color,
) {
    companion object {
        fun dark(primary: Color = Palette.Emerald) = ExtraColors(
            live = Palette.Amber,
            recording = Palette.Coral,
            success = Palette.Emerald,
            progressFill = primary,
            hud = Palette.SurfaceLow.copy(alpha = 0.86f),
        )

        fun light(primary: Color = Palette.EmeraldOnLight) = ExtraColors(
            live = Palette.AmberOnLight,
            recording = Palette.CoralOnLight,
            success = Palette.EmeraldOnLight,
            progressFill = primary,
            hud = Palette.PaperSoft.copy(alpha = 0.92f),
        )
    }
}

val LocalExtraColors = staticCompositionLocalOf { ExtraColors.dark() }
