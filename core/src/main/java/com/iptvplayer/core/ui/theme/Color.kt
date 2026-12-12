package com.iptvplayer.core.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The app palette, taken verbatim from the exported design system.
 *
 * Two rules keep the interface coherent:
 * - The neutrals are tonal, never pure black. Surfaces climb from
 *   [SurfaceLowest] to [SurfaceHighest] so an elevated card is a lighter slab
 *   instead of a border on a void.
 * - Colour carries meaning, not decoration. [Emerald] is focus and progress,
 *   [Amber] is "live" and "audio active", [Coral] is recording and errors.
 */
internal object Palette {
    // Brand: emerald.
    val Emerald = Color(0xFF4EDEA3)
    val EmeraldOn = Color(0xFF003824)
    val EmeraldContainer = Color(0xFF10B981)
    val EmeraldOnContainer = Color(0xFF00422B)
    val EmeraldDeep = Color(0xFF006C49)

    // Live and audio badges.
    val Amber = Color(0xFFFFB95F)
    val AmberOn = Color(0xFF472A00)
    val AmberContainer = Color(0xFFEE9800)
    val AmberOnContainer = Color(0xFF5B3800)

    // Recording, destructive and alert states.
    val Coral = Color(0xFFFFB3AF)
    val CoralOn = Color(0xFF650911)
    val CoralContainer = Color(0xFFFC7C78)
    val CoralOnContainer = Color(0xFF711419)

    val ErrorSoft = Color(0xFF93000A)
    val ErrorOnSoft = Color(0xFFFFDAD6)

    // Tonal dark surfaces, darkest to lightest.
    val SurfaceLowest = Color(0xFF0A0E14)
    val Night = Color(0xFF10141A)
    val SurfaceLow = Color(0xFF181C22)
    val SurfaceContainer = Color(0xFF1C2026)
    val SurfaceHigh = Color(0xFF262A31)
    val SurfaceHighest = Color(0xFF31353C)
    val SurfaceBright = Color(0xFF353940)

    val OnSurface = Color(0xFFDFE2EB)
    val SurfaceVariant = Color(0xFF3C4A42)
    val OnSurfaceVariant = Color(0xFFBBCABF)
    val Outline = Color(0xFF86948A)
    val OutlineVariant = Color(0xFF3C4A42)
    val InverseSurface = Color(0xFFDFE2EB)
    val InverseOnSurface = Color(0xFF2D3137)

    /** Only for content letterboxing and the scrim behind video. */
    val Black = Color(0xFF000000)

    // Light surfaces for phones: the same green-tinted neutrals, inverted.
    val Paper = Color(0xFFF2F6F4)
    val PaperSoft = Color(0xFFFBFDFC)
    val PaperSlate = Color(0xFFE1E9E5)
    val InkText = Color(0xFF121915)
    val InkSecondary = Color(0xFF41544B)
    val OutlineLight = Color(0xFFB4C2BB)
    val EmeraldOnLight = Color(0xFF1B7F5C)
    val AmberOnLight = Color(0xFF8A5200)
    val CoralOnLight = Color(0xFFA3272C)
}
