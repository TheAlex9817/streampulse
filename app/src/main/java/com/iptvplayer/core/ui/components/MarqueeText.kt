package com.iptvplayer.core.ui.components

import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.delay

/** How long the text rests before it starts moving, and again at the end. */
private const val MARQUEE_HOLD_MS = 1_200

/** How long the travel from one end to the other takes. */
private const val MARQUEE_TRAVEL_MS = 2_200

/**
 * A single line of text that scrolls when it does not fit and the row holds the
 * focus.
 *
 * A television list gives a name one line. An ellipsis hides the end of the
 * name, and the name is what tells two channels apart, so the focused row
 * moves the text instead: it slides to the end, rests, and comes back. The
 * unfocused row keeps the ellipsis, because a list of moving text is noise.
 *
 * The movement happens inside a horizontal scroll, which clips the text to its
 * own space: a text that is simply translated would spill over the row.
 */
@Composable
fun MarqueeText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    focused: Boolean = false,
) {
    if (!focused) {
        Text(
            text = text,
            style = style,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier,
        )
        return
    }

    val scroll = rememberScrollState()
    var textWidth by remember { mutableIntStateOf(0) }
    var viewWidth by remember { mutableIntStateOf(0) }

    LaunchedEffect(text, textWidth, viewWidth) {
        val travel = textWidth - viewWidth
        if (travel <= 0) {
            scroll.scrollTo(0)
            return@LaunchedEffect
        }
        while (true) {
            delay(MARQUEE_HOLD_MS.toLong())
            scroll.animateScrollTo(travel, tween(MARQUEE_TRAVEL_MS))
            delay(MARQUEE_HOLD_MS.toLong())
            scroll.animateScrollTo(0, tween(MARQUEE_TRAVEL_MS))
        }
    }

    Box(
        modifier = modifier
            .onSizeChanged { viewWidth = it.width }
            .horizontalScroll(scroll),
    ) {
        Text(
            text = text,
            style = style,
            color = color,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            modifier = Modifier.onSizeChanged { textWidth = it.width },
        )
    }
}
