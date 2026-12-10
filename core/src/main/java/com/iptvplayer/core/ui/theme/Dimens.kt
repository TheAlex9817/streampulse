package com.iptvplayer.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * Spacing scale of the design system.
 *
 * Screens use these instead of loose `dp` literals so the rhythm survives when a
 * guideline changes: 4 for a hairline gap, 8 inside a row, 16 between cards, 24
 * between sections, 32 and 40 for page-level breathing room.
 */
object AppSpacing {
    val Xs = 4.dp
    val Sm = 8.dp
    val Md = 16.dp
    val Lg = 24.dp
    val Xl = 32.dp
    val Section = 40.dp
    val Page = 32.dp
}

/**
 * Radius scale: 6 for chips inside a card, 10 for inputs, 12 for cards, 16 for
 * panels, 24 for sheets and the shell pill. `Pill` is the only fully round shape.
 */
object AppRadius {
    val Sm = 6.dp
    val Md = 10.dp
    val Lg = 12.dp
    val Xl = 16.dp
    val Xxl = 24.dp

    val SmShape = RoundedCornerShape(Sm)
    val MdShape = RoundedCornerShape(Md)
    val LgShape = RoundedCornerShape(Lg)
    val XlShape = RoundedCornerShape(Xl)
    val XxlShape = RoundedCornerShape(Xxl)
    val PillShape = RoundedCornerShape(9999.dp)
}

/**
 * The minimum comfortable touch target. A chip that looks small on a television
 * still needs this height on a phone, so every interactive row reserves it.
 */
val MinimumTouchTarget = 48.dp

/** Motion of the design system: a fast focus shift, a slower HUD entrance. */
object AppMotion {
    const val FocusShiftMs = 120
    const val HudEnterMs = 220
    const val HudExitMs = 150
}
