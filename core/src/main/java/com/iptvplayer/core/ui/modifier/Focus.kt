package com.iptvplayer.core.ui.modifier

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * TV focus affordances: the element grows slightly and gains a border while it
 * holds D-pad focus. Scaling happens in the draw phase, so it never shifts the
 * layout of neighbours.
 */
fun Modifier.tvFocusable(
    shape: Shape,
    scale: Float = 1.1f,
    borderWidth: Dp = 2.dp,
    borderColor: Color = Color.Unspecified,
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val currentScale by animateFloatAsState(
        targetValue = if (focused) scale else 1f,
        label = "tvFocusScale",
    )
    this
        .onFocusChanged { focused = it.isFocused }
        .graphicsLayer {
            scaleX = currentScale
            scaleY = currentScale
            shadowElevation = if (focused) 16f else 0f
            cameraDistance = 12f * density
        }
        .then(
            if (borderColor == Color.Unspecified) {
                Modifier
            } else {
                Modifier.border(
                    width = borderWidth,
                    color = if (focused) borderColor else Color.Transparent,
                    shape = shape,
                )
            },
        )
}
