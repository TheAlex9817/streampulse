package com.iptvplayer.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.iptvplayer.core.ui.modifier.tvFocusable
import com.iptvplayer.core.ui.theme.AppRadius
import com.iptvplayer.core.ui.theme.AppSpacing
import com.iptvplayer.core.ui.theme.MinimumTouchTarget
import com.iptvplayer.core.ui.theme.monoStyle

/**
 * The primitives of the design system, so every screen draws the same pill, the
 * same chip and the same badge instead of re-deriving them from Material.
 *
 * Nothing here holds state or knows a feature: they are visual contracts.
 */

/** The shell container: a pill of surface-container-low with a hairline edge. */
@Composable
fun AppPill(
    modifier: Modifier = Modifier,
    contentPadding: Dp = AppSpacing.Xs,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .clip(AppRadius.PillShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, AppRadius.PillShape)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        content = content,
    )
}

/**
 * A tab of the shell. The selected one is a filled emerald pill; the rest stay
 * quiet until focused, which is the focus ring's job on a television.
 */
@Composable
fun PillTab(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The design rings the selected tab outside its fill, with a gap of the bar
    // showing through. A ring drawn on the pill itself would either vanish into
    // the emerald or read as a dark box, so the ring lives on an outer box with
    // 2 dp of padding acting as the offset.
    var focused by remember { mutableStateOf(false) }
    val container = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        Color.Transparent
    }
    val content = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier = modifier
            .clip(AppRadius.PillShape)
            .border(
                width = 2.dp,
                // Near-white both on the emerald fill and on the dark bar: one
                // ring colour that never disappears and never reads as a box.
                color = if (focused) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                shape = AppRadius.PillShape,
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(2.dp),
    ) {
        Row(
            modifier = Modifier
                .clip(AppRadius.PillShape)
                .background(container)
                .defaultMinSize(minHeight = 44.dp)
                .padding(horizontal = AppSpacing.Md, vertical = AppSpacing.Sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = content,
                maxLines = 1,
            )
        }
    }
}

/**
 * Ring colour of a selectable chip.
 *
 * An emerald ring on an emerald chip disappears, which is why a selected chip
 * looked unselected while the viewer was on it. The surface colour separates it
 * from the fill; everything else keeps the accent.
 */
@Composable
fun chipFocusColor(selected: Boolean): Color = if (selected) {
    // Light: on an emerald chip a dark ring reads as an edge, not as focus.
    MaterialTheme.colorScheme.onSurface
} else {
    MaterialTheme.colorScheme.primary
}

/** How loud a button is: one primary action per screen, the rest tonal. */
enum class PillTone { Primary, Tonal, Danger }

/**
 * A pill button. [PillTone.Primary] is the emerald call to action ("Ver en
 * directo", "Reproducir"); tonal is everything beside it.
 */
@Composable
fun PillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: PillTone = PillTone.Tonal,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
) {
    val container = when {
        !enabled -> MaterialTheme.colorScheme.surfaceContainerHigh
        tone == PillTone.Primary -> MaterialTheme.colorScheme.primary
        tone == PillTone.Danger -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val content = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
        tone == PillTone.Primary -> MaterialTheme.colorScheme.onPrimary
        tone == PillTone.Danger -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val horizontal = if (tone == PillTone.Primary) AppSpacing.Lg else AppSpacing.Md
    Row(
        modifier = modifier
            .clip(AppRadius.PillShape)
            .background(container)
            .then(
                if (tone == PillTone.Tonal) {
                    Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, AppRadius.PillShape)
                } else {
                    Modifier
                },
            )
            // tvFocusable is composed: its focus observer only sees a focus
            // target that comes after it in the chain, so the clickable must
            // stay below. A primary pill is filled with the accent, so the ring
            // takes the surface colour there.
            .tvFocusable(
                AppRadius.PillShape,
                borderColor = if (tone == PillTone.Primary) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.primary
                },
            )
            .clickable(enabled = enabled, onClick = onClick)
            // After the focus target, or the requester does not bind.
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .defaultMinSize(minHeight = 44.dp)
            .padding(horizontal = horizontal, vertical = AppSpacing.Sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(if (tone == PillTone.Primary) 20.dp else 18.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = content,
            maxLines = 1,
        )
    }
}

/** A 44 dp round icon action: back, cast, picture-in-picture, settings. */
@Composable
fun IconPill(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .tvFocusable(CircleShape, borderColor = MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick)
            .defaultMinSize(minWidth = MinimumTouchTarget, minHeight = MinimumTouchTarget),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * "En directo" / "Audio activo": amber, uppercase, with the dot that tells the
 * eye it is a state and not a label.
 */
@Composable
fun LiveBadge(
    label: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(AppRadius.PillShape)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = AppSpacing.Sm, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Xs),
    ) {
        Spacer(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSecondaryContainer),
        )
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 1,
        )
    }
}

/** A measurement: "1080p · 4.3 Mbps", "4.3 Mbps · 50 fps", a channel number. */
@Composable
fun MonoTag(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    bordered: Boolean = true,
) {
    Text(
        text = text,
        style = monoStyle(small = false),
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Clip,
        modifier = modifier
            .clip(AppRadius.PillShape)
            .then(
                if (bordered) {
                    Modifier
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.9f))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, AppRadius.PillShape)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = if (bordered) AppSpacing.Sm else 0.dp, vertical = if (bordered) 3.dp else 0.dp),
    )
}

/** The small mono line of the design: times, counts, channel numbers. */
@Composable
fun MonoLabel(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Text(
        text = text,
        style = monoStyle(small = true),
        color = color,
        maxLines = 1,
        // A mono line that does not fit is a measurement, not prose: ellipsis
        // says "there is more" where a silent cut reads as broken data.
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** A title with an optional trailing hint, used above every block of a screen. */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .padding(vertical = AppSpacing.Sm)
            .defaultMinSize(minHeight = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (trailing != null) {
            Spacer(Modifier.width(AppSpacing.Md))
            trailing()
        }
    }
}
