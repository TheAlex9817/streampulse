package com.iptvplayer.core.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * App palette. Designed TV-first: very dark surfaces (less eye strain and a
 * better contrast against video) plus a high-legibility blue accent that reads
 * well from across a living room.
 */
internal object Palette {
    // Primary accent (Apple-style vibrant blue)
    val Azure = Color(0xFF0A84FF)
    val AzureDeep = Color(0xFF0040DD)
    val AzureSoft = Color(0xFF64B5FF)

    // Secondary: amber for time / programme data
    val Amber = Color(0xFFFFB454)
    val AmberDeep = Color(0xFF5C3B10)

    // Tertiary: violet for EPG / metadata
    val Violet = Color(0xFFA78BFA)
    val VioletDeep = Color(0xFF3B2E63)

    // Live / recording reds
    val Live = Color(0xFFFF5A5A)
    val LiveDeep = Color(0xFF5A1E1E)

    val Green = Color(0xFF6BD39A)
    val GreenDeep = Color(0xFF123B27)

    // Dark neutrals (Apple TV: near-black with subtle elevation)
    val Ink = Color(0xFF000000)
    val Night = Color(0xFF0A0A0A)
    val NightSoft = Color(0xFF1C1C1E)
    val Slate = Color(0xFF2C2C2E)
    val SlateHigh = Color(0xFF3A3A3C)
    val Outline = Color(0xFF38383A)
    val OutlineSoft = Color(0xFF2C2C2E)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFEBEBF5) // 60% in Apple's spec, approximated

    // Light neutrals (light theme for phones)
    val Paper = Color(0xFFF6F8FC)
    val PaperSoft = Color(0xFFFFFFFF)
    val PaperSlate = Color(0xFFE4E9F2)
    val InkText = Color(0xFF10151C)
    val InkSecondary = Color(0xFF4A5364)
    val OutlineLight = Color(0xFFB9C2D0)
    val AzureOnLight = Color(0xFF0A63A8)
}
