package com.iptvplayer.core.ui.modifier

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.iptvplayer.core.ui.theme.AppMotion
import com.iptvplayer.core.ui.theme.MinimumTouchTarget

/**
 * TV focus affordances: a 2 dp accent ring, a soft lift and a small growth, all
 * animated with the design system's 120 ms focus shift.
 *
 * The scale happens in the draw phase, so it never shifts the layout of
 * neighbours, and it stays small: a 10 % growth on a full-width row pushes it
 * over the row above.
 *
 * Touch is unaffected: this only reacts to focus, which a finger never takes.
 */
fun Modifier.tvFocusable(
    shape: Shape,
    scale: Float = 1.06f,
    borderWidth: Dp = 2.dp,
    borderColor: Color = Color.Unspecified,
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val currentScale by animateFloatAsState(
        targetValue = if (focused) scale else 1f,
        animationSpec = tween(AppMotion.FocusShiftMs),
        label = "tvFocusScale",
    )
    val ring = if (borderColor == Color.Unspecified) MaterialTheme.colorScheme.primary else borderColor
    this
        .onFocusChanged { focused = it.isFocused }
        .graphicsLayer {
            scaleX = currentScale
            scaleY = currentScale
            // No shadow here: a layer without a shape draws its elevation as a
            // rectangle, which shows through inside a pill or a rounded card as
            // a lighter slab. The ring and the growth are the focus feedback.
            cameraDistance = 12f * density
        }
        .border(
            width = borderWidth,
            color = if (focused) ring else Color.Transparent,
            shape = shape,
        )
}

/**
 * The ring for cards that must not move: a channel card, a guide block, a poster.
 *
 * Growing a card inside a grid covers its neighbour, so the focus state is told
 * with the ring, a tonal step of the surface and a shadow instead of scale.
 */
fun Modifier.focusRing(
    shape: Shape,
    color: Color = Color.Unspecified,
    borderWidth: Dp = 2.dp,
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val ring = if (color == Color.Unspecified) MaterialTheme.colorScheme.primary else color
    this
        .onFocusChanged { focused = it.isFocused }
        // No elevation either: a layer without a shape casts a rectangular
        // shadow, which is exactly the slab this ring is meant to replace.
        .clip(shape)
        .background(
            when {
                focused -> MaterialTheme.colorScheme.surfaceContainerHigh
                else -> Color.Transparent
            },
            shape,
        )
        .border(
            width = borderWidth,
            color = if (focused) ring else Color.Transparent,
            shape = shape,
        )
}

/**
 * A clear D-pad focus ring for a whole row: the container lights up when any
 * control inside it has focus, so the viewer can see where they are from the
 * sofa. Unlike [tvFocusable] it does not scale, which suits full-width rows.
 */
fun Modifier.focusHighlight(
    shape: Shape = RoundedCornerShape(12.dp),
    color: Color = Color.Unspecified,
): Modifier = composed {
    var hasFocus by remember { mutableStateOf(false) }
    val accent = if (color == Color.Unspecified) MaterialTheme.colorScheme.primary else color
    this
        .onFocusChanged { hasFocus = it.hasFocus }
        .then(
            if (hasFocus) {
                Modifier
                    .border(2.dp, accent, shape)
                    .background(accent.copy(alpha = 0.14f), shape)
            } else {
                Modifier
            },
        )
}

/**
 * The smallest comfortable finger target. A chip that reads well on a television
 * looks tiny on a phone, and the design system asks for a real touch area.
 */
fun Modifier.minTouchTarget(): Modifier = composed {
    defaultMinSize(minWidth = MinimumTouchTarget, minHeight = MinimumTouchTarget)
}
