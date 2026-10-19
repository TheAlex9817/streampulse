package com.iptvplayer.core.ui.modifier

import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Caps the width of a column of content.
 *
 * A television is 1920 dp wide, and a form that fills it puts a text field
 * next to the edge of the screen with a thousand dp of nothing beside it. The
 * content keeps a readable measure and the caller centres it.
 */
fun Modifier.readableWidth(maxWidth: Dp = 880.dp): Modifier = widthIn(max = maxWidth)
