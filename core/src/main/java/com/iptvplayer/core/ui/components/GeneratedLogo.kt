package com.iptvplayer.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Deterministic stand-in for a channel or title whose artwork is missing.
 *
 * Provider panels routinely publish dead logo URLs, and a wall of identical
 * grey TV icons reads as "broken". A tile with the initials of the name instead
 * looks deliberate, identifies the channel at a glance and needs no network
 * round-trip.
 *
 * The tiles are tonal, not saturated: a grid of forty posters should look like
 * the rest of the app, and the emerald of focus has to stay the brightest thing
 * on screen.
 */
private val GeneratedLogoColors = listOf(
    Color(0xFF1E4636),
    Color(0xFF243845),
    Color(0xFF33304A),
    Color(0xFF43382A),
    Color(0xFF2A4238),
    Color(0xFF2E3A40),
    Color(0xFF3B3040),
    Color(0xFF3A3B2C),
    Color(0xFF2B3A34),
    Color(0xFF343036),
)

/** Words that add no information to an initials tile. */
private val IgnoredWords = setOf(
    "tv", "hd", "fhd", "uhd", "sd", "hdr", "hevc", "4k", "8k", "en", "la", "el", "de",
)

@Composable
fun GeneratedLogo(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    corner: Dp = 8.dp,
    fontSize: TextUnit = (size.value * 0.34f).sp,
) {
    val initials = remember(name) { initialsOf(name) }
    val color = remember(name) { colorFor(name) }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .background(
                Brush.linearGradient(
                    colors = listOf(color, color.copy(alpha = 0.72f)),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initials,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = fontSize,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

/** Compiled once: the initials of every tile were building three regexes each. */
private val GroupTag = Regex("\\|.*?\\|")
private val NotAName = Regex("[^\\p{L}\\p{N}\\s+]")
private val Spaces = Regex("\\s+")

/** One to three letters that identify [name] on a small tile. */
internal fun initialsOf(name: String): String {
    val cleaned = name
        .replace(GroupTag, " ")
        .replace(NotAName, " ")
    val words = cleaned.split(Spaces)
        .filter { it.isNotBlank() }
        .filter { it.lowercase() !in IgnoredWords }
        .filterNot { word -> word.all { it.isDigit() } }
    val take = if (words.size >= 2) 2 else 1
    val letters = words.take(take).mapNotNull { it.firstOrNull()?.uppercaseChar() }
    return if (letters.isEmpty()) {
        name.trim().take(1).uppercase().ifBlank { "?" }
    } else {
        letters.joinToString("")
    }
}

/** Stable colour per name; the same channel always gets the same tile. */
internal fun colorFor(name: String): Color {
    var hash = 0
    for (c in name) hash = hash * 31 + c.code
    val index = (hash % GeneratedLogoColors.size + GeneratedLogoColors.size) % GeneratedLogoColors.size
    return GeneratedLogoColors[index]
}


