package com.iptvplayer.feature.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.iptvplayer.R as AppR
import com.iptvplayer.core.R
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.common.sanitizeImageUrl
import com.iptvplayer.core.data.logo.PublicLogoIndex
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.components.GeneratedLogo
import com.iptvplayer.core.ui.components.MonoLabel
import com.iptvplayer.core.ui.modifier.focusRing
import com.iptvplayer.core.ui.theme.MinimumTouchTarget
import com.iptvplayer.core.ui.modifier.tvFocusable
import com.iptvplayer.core.ui.theme.AppRadius
import com.iptvplayer.core.ui.theme.AppSpacing
import com.iptvplayer.core.ui.theme.LocalIsTv
import com.iptvplayer.feature.guide.spoilerTitle

/**
 * One channel card of the two-column grid: number, logo, name, what is on air,
 * the progress of the programme and the measured picture quality.
 *
 * The card is one focusable surface that plays the channel; the star and the EPG
 * mapping are small buttons inside it, reachable with the D-pad but never in the
 * way of the pointer. The focus state is a 2 dp emerald ring and a tonal step,
 * not a growth: a scaling card would cover its neighbour in the grid.
 *
 * [ChannelRow] keeps its name because search reuses it as a full-width row; the
 * layout is a card, so both call sites get the same visual contract.
 */
@Composable
fun ChannelRow(
    stream: Stream,
    program: EpgProgram?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    showProgress: Boolean = true,
    onMapEpg: ((Stream) -> Unit)? = null,
    isFavourite: Boolean = false,
    onToggleFavourite: (() -> Unit)? = null,
    onManage: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    quality: String? = null,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    onBlur: (() -> Unit)? = null,
    previewActive: Boolean = false,
    onPreview: (() -> Unit)? = null,
) = ChannelRow(
    // What the user chose wins over what the provider shipped.
    name = stream.customName?.takeIf { it.isNotBlank() } ?: stream.displayName,
    logoUrl = stream.effectiveLogoUrl,
    channelNumber = stream.manualNumber ?: stream.channelNumber,
    program = program,
    onClick = onClick,
    modifier = modifier,
    highlighted = highlighted,
    showProgress = showProgress,
    onMapEpg = onMapEpg?.let { cb -> { cb(stream) } },
    isFavourite = isFavourite,
    onToggleFavourite = onToggleFavourite,
    onManage = onManage,
    onLongPress = onLongPress,
    quality = quality,
    focusRequester = focusRequester,
    onFocused = onFocused,
    onBlur = onBlur,
    previewActive = previewActive,
    onPreview = onPreview,
)

/**
 * The same card for callers that only hold the pieces: search results come from a
 * SQL join, so there is no full [Stream] to pass around.
 */
@Composable
fun ChannelRow(
    name: String,
    logoUrl: String?,
    channelNumber: Int?,
    program: EpgProgram?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    showProgress: Boolean = true,
    onMapEpg: (() -> Unit)? = null,
    isFavourite: Boolean = false,
    onToggleFavourite: (() -> Unit)? = null,
    onManage: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    quality: String? = null,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    onBlur: (() -> Unit)? = null,
    previewActive: Boolean = false,
    onPreview: (() -> Unit)? = null,
) {
    val isTv = LocalIsTv.current
    val shape = RoundedCornerShape(AppRadius.Lg)
    val now = System.currentTimeMillis()
    var contentFocused by remember { mutableStateOf(false) }
    // Shared between the key-down and key-up halves of one press.
    var longPressFired by remember { mutableStateOf(false) }
    val progress = if (showProgress && program != null) program.progressAt(now) else 0f

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 80.dp)
            .clip(shape)
            .background(
                if (highlighted) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainer
                },
            )
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .focusRing(shape)
            .then(
                if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier,
            )
            .onFocusChanged {
                val wasFocused = contentFocused
                contentFocused = it.isFocused
                if (it.isFocused) onFocused?.invoke() else if (wasFocused) onBlur?.invoke()
            }
            // The pointer path (phones) and, innermost, the key path. The key
            // handler must see the event before clickable: otherwise clickable
            // runs its own press, and the key-up after a long press plays the
            // channel over the menu.
            .clickable(onClick = onClick)
            .onKeyEvent { event ->
                val center = event.key == Key.DirectionCenter ||
                    event.key == Key.Enter || event.key == Key.NumPadEnter
                if (!center) return@onKeyEvent false
                when (event.type) {
                    KeyEventType.KeyDown -> {
                        // A held remote repeats the key; some remotes flag a
                        // single event as a long press instead.
                        val held = event.nativeKeyEvent.repeatCount >= 1 ||
                            event.nativeKeyEvent.flags and
                            android.view.KeyEvent.FLAG_LONG_PRESS != 0
                        if (!held) {
                            longPressFired = false
                        } else if (onLongPress != null && !longPressFired) {
                            longPressFired = true
                            onLongPress()
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        val wasLong = longPressFired
                        longPressFired = false
                        if (!wasLong) onClick()
                        true
                    }
                    else -> false
                }
            }
            .padding(horizontal = if (isTv) 12.dp else AppSpacing.Sm, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The channel number is a mono column: digits never shift while zapping.
        Text(
            text = channelNumber?.toString() ?: "—",
            style = com.iptvplayer.core.ui.theme.monoStyle(small = true),
            color = if (contentFocused) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            modifier = Modifier.width(if (isTv) 24.dp else 20.dp),
        )
        Spacer(Modifier.width(if (isTv) AppSpacing.Sm else AppSpacing.Xs))
        ChannelLogo(
            url = logoUrl,
            contentDescription = name,
            name = name,
            width = 48.dp,
            size = 48.dp,
        )
        Spacer(Modifier.width(if (isTv) 12.dp else AppSpacing.Sm))
        Column(modifier = Modifier.weight(1f)) {
            // The name owns its line: sharing it with the telemetry cut a
            // channel like "M+ LaLiga TV FHD HEVC" down to "[ES] M+...".
            Text(
                text = name,
                // One step below the card title of the design: a television
                // gives the grid 425 dp per card, and provider names such as
                // "[ES] (En Pruebas) M+ LaLiga HDR" need the room. The weight
                // keeps the hierarchy the size alone would lose.
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    // Without a guide there is nothing to say here: the hero
                    // already states it, and the card keeps the room for the
                    // telemetry instead of cutting "No programme informa…".
                    text = program?.let { current ->
                        val title = spoilerTitle(current.title)
                        "$title  ·  ${TimeFormat.range(current.startUtc, current.endUtc)}"
                    } ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (quality != null) {
                    Spacer(Modifier.width(AppSpacing.Sm))
                    MonoLabel(
                        text = quality,
                        color = if (contentFocused) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            if (progress > 0f) {
                Spacer(Modifier.height(AppSpacing.Xs))
                LinearProgressIndicator(
                    progress = { progress },
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                )
            }
        }
        if (onPreview != null) {
            if (isTv) Spacer(Modifier.width(AppSpacing.Xs))
            CardAction(
                icon = if (previewActive) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                description = stringResource(
                    if (previewActive) {
                        AppR.string.live_home_preview_stop
                    } else {
                        AppR.string.live_home_preview_channel
                    },
                ),
                tint = if (previewActive) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                onClick = onPreview,
            )
        }
        if (onToggleFavourite != null) {
            if (isTv) Spacer(Modifier.width(AppSpacing.Xs))
            CardAction(
                icon = if (isFavourite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                description = stringResource(R.string.favourite_toggle),
                tint = if (isFavourite) {
                    MaterialTheme.colorScheme.secondary
                } else {
                    MaterialTheme.colorScheme.outline
                },
                onClick = onToggleFavourite,
            )
        }
    }
}

/** Present for the D-pad, quiet for the eye. */
@Composable
private fun CardAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(MinimumTouchTarget)
            .clip(AppRadius.MdShape)
            .tvFocusable(AppRadius.MdShape, borderColor = MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
fun ChannelLogo(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 44.dp,
    width: androidx.compose.ui.unit.Dp = size,
    name: String? = null,
) {
    val shape = RoundedCornerShape(AppRadius.Md)
    Box(
        modifier = modifier
            .size(width = width, height = size)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        contentAlignment = Alignment.Center,
    ) {
        val providerUrl = remember(url) { sanitizeImageUrl(url) }
        var providerFailed by remember(providerUrl) { mutableStateOf(false) }
        // Offline iptv-org index: a real logo by channel name when the panel's
        // own URL is missing or dead.
        val publicUrl = rememberFallbackLogoUrl(providerUrl, providerFailed, name)
        var publicFailed by remember(publicUrl) { mutableStateOf(false) }
        val shown = when {
            !providerUrl.isNullOrBlank() && !providerFailed -> providerUrl
            !publicUrl.isNullOrBlank() && !publicFailed -> publicUrl
            else -> null
        }
        if (shown == null) {
            // Neither the panel nor the public index has a working logo: a
            // coloured initials tile still identifies the channel.
            GeneratedLogo(
                name = name ?: contentDescription.orEmpty(),
                modifier = Modifier.fillMaxSize(),
                size = size,
                corner = 8.dp,
            )
        } else {
            AsyncImage(
                model = shown,
                contentDescription = contentDescription,
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                onError = {
                    if (shown == providerUrl) providerFailed = true else publicFailed = true
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp),
            )
        }
    }
}

/**
 * The public-index logo for a channel, resolved only when the provider URL is
 * missing or has failed. The lookup is remembered by channel name, so a
 * changed channel resolves again and a recomposition of the same one does not.
 */
@Composable
internal fun rememberFallbackLogoUrl(
    providerUrl: String?,
    providerFailed: Boolean,
    name: String?,
    resolvePublic: (String?) -> String? = PublicLogoIndex::resolve,
): String? {
    if (!providerUrl.isNullOrBlank() && !providerFailed) return null
    val publicUrl = remember(name) { resolvePublic(name) }
    // The provider URL already failed and the index points at the same
    // string: showing it again would retry it forever. Checked outside
    // remember(name), so a changed provider URL can still use it.
    if (providerFailed && publicUrl == providerUrl) return null
    return publicUrl
}

/** Looks up the programme on air for a stream inside a now-playing map. */
internal fun Stream.nowPlayingIn(programs: Map<String, EpgProgram>): EpgProgram? {
    val key = epgKey ?: return null
    return programs[EpgProgram.mapKey(playlistId, key)]
}
