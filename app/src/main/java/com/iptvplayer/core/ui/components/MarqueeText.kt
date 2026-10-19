package com.iptvplayer.core.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.delay

/** How long a name rests before it starts moving, and again when it reaches the end. */
private const val MARQUEE_HOLD_MS = 1_200

/** How long the travel from one end to the other takes. */
private const val MARQUEE_TRAVEL_MS = 2_200

/**
 * A single line of text that scrolls when it does not fit and the row holds the
 * focus.
 *
 * A television list gives a name one line. An ellipsis hides the end of the
 * name, and a name is what tells two channels apart, so the focused row moves
 * the text instead: it slides to the end, rests, and comes back. The unfocused
 * row keeps the ellipsis, because a list of moving text is noise.
 */
@Composable
fun MarqueeText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    focused: Boolean = false,
) {
    val offset = remember { Animatable(0f) }
    var textWidth by remember { mutableIntStateOf(0) }
    var boxWidth by remember { mutableIntStateOf(0) }
    val overflow = textWidth > boxWidth && boxWidth > 0

    LaunchedEffect(focused, overflow, text) {
        if (!focused || !overflow) {
            offset.snapTo(0f)
            return@LaunchedEffect
        }
        val travel = (textWidth - boxWidth).toFloat()
        while (true) {
            delay(MARQUEE_HOLD_MS.toLong())
            offset.animateTo(travel, tween(MARQUEE_TRAVEL_MS))
            delay(MARQUEE_HOLD_MS.toLong())
            offset.animateTo(0f, tween(MARQUEE_TRAVEL_MS))
        }
    }

    androidx.compose.material3.Text(
        text = text,
        style = style,
        color = color,
        maxLines = 1,
        softWrap = false,
        // The focused row clips the text and moves it; the rest keeps the
        // ellipsis that says there is more.
        overflow = if (focused) TextOverflow.Clip else TextOverflow.Ellipsis,
        modifier = modifier
            .layout { measurable, constraints ->
                // Measured without a width limit: the placeable is the natural
                // width of the text, which is what decides whether it fits.
                val placeable = measurable.measure(Constraints())
                textWidth = placeable.width
                boxWidth = constraints.maxWidth
                layout(constraints.maxWidth, placeable.height) { placeable.placeRelative(0, 0) }
            }
            .graphicsLayer { translationX = offset.value }
            .drawWithContent { clipRect(right = size.width) { this@drawWithContent.drawContent() } },
    )
}
