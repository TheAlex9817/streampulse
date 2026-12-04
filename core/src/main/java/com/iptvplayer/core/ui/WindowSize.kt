package com.iptvplayer.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration

/**
 * How much room the app has.
 *
 * The layout used to branch on a single `isTv` flag, which cannot tell a
 * tablet from a television: both are wide, but a tablet is narrow enough for
 * two columns and a television for five. The three classes below are the
 * Material window size classes, computed here so the app needs no extra
 * dependency.
 */
enum class WindowWidth {
    /** A phone in portrait: one column, bottom navigation, filters as chips. */
    Compact,

    /** A tablet or a phone in landscape: a side rail, filters as chips. */
    Medium,

    /** A television: a side rail, a vertical filter column, a wide grid. */
    Expanded,
    ;

    val isCompact: Boolean get() = this == Compact
    val isExpanded: Boolean get() = this == Expanded
}

/** The width class of the window the app is running in. */
val LocalWindowWidth = staticCompositionLocalOf { WindowWidth.Expanded }

/** Reads the width class of a width expressed in dp. */
fun windowWidthOf(screenWidthDp: Int): WindowWidth = when {
    screenWidthDp < 600 -> WindowWidth.Compact
    screenWidthDp < 840 -> WindowWidth.Medium
    else -> WindowWidth.Expanded
}

/**
 * Publishes the width class of the current configuration.
 *
 * The configuration is a composition local, so the whole tree recomposes once
 * when the window is resized, and every screen below reads the class from the
 * local instead of measuring the window itself.
 */
@Composable
fun ProvideWindowWidth(content: @Composable () -> Unit) {
    val width = windowWidthOf(LocalConfiguration.current.screenWidthDp)
    CompositionLocalProvider(LocalWindowWidth provides width, content = content)
}
