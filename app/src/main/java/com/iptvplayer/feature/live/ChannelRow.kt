package com.iptvplayer.feature.live

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.iptvplayer.core.R
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.common.sanitizeImageUrl
import com.iptvplayer.core.data.logo.PublicLogoIndex
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.LocalWindowWidth
import com.iptvplayer.core.ui.components.GeneratedLogo
import com.iptvplayer.core.ui.components.MarqueeText
import com.iptvplayer.core.ui.modifier.tvFocusable

/**
 * One row of the channel list: number, logo, name and what is on air right now.
 *
 * The row is deliberately dense — a playlist can hold thousands of channels and
 * the user needs to scan them fast. On a television the list can be 1 400 dp
 * wide, so the content is capped and the star and EPG-map buttons follow the
 * content instead of floating 700 dp away at the far end of the row.
 *
 * On TV the main content (logo + name + programme) is one focusable element that
 * plays the channel, while the star and EPG-map buttons are separate focusable
 * elements so D-pad navigation can reach them. On touch the whole row still
 * behaves as a single tappable surface.
 *
 * The type roles keep the two lines apart at TV's larger type scale: the name
 * is [MaterialTheme.typography.titleMedium] and the on-air line the smaller
 * [MaterialTheme.typography.bodySmall], so the eye can tell which is which.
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
)

/**
 * The same row for callers that only hold the pieces: search results come from a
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
) {
    val shape = RoundedCornerShape(12.dp)
    val now = System.currentTimeMillis()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(shape)
            .background(
                when {
                    highlighted -> MaterialTheme.colorScheme.primaryContainer
                    else -> MaterialTheme.colorScheme.surfaceContainerLow
                },
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (channelNumber != null) {
                Text(
                    text = channelNumber.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(32.dp),
                )
            }
            // Main content: focusable + clickable for playing the channel.
            //
            // On a television the content takes only what it needs, so the row
            // buttons stay next to the channel instead of drifting to the far
            // edge of a 1 900 dp screen. On a phone it fills the row, because
            // there is no room for anything else.
            // The content takes the room the row has, so a long channel name
            // uses the space instead of being cut next to an empty screen.
            var contentFocused by remember { mutableStateOf(false) }
            // Shared between the key-down and key-up halves of one press.
            var longPressFired by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (focusRequester != null) {
                            Modifier.focusRequester(focusRequester)
                        } else {
                            Modifier
                        },
                    )
                    .onFocusChanged {
                        contentFocused = it.isFocused
                        if (it.isFocused) onFocused?.invoke()
                    }
                    .tvFocusable(shape = shape, borderColor = MaterialTheme.colorScheme.primary)
                    // The pointer path (phones) and, innermost, the key path.
                    // The key handler must see the event before clickable:
                    // otherwise clickable runs its own press, and the key-up
                    // after a long press plays the channel over the menu.
                    .clickable(onClick = onClick)
                    .onKeyEvent { event ->
                        val center = event.key == Key.DirectionCenter ||
                            event.key == Key.Enter || event.key == Key.NumPadEnter
                        if (!center) return@onKeyEvent false
                        when (event.type) {
                            KeyEventType.KeyDown -> {
                                // A held remote repeats the key; some remotes
                                // flag a single event as a long press instead.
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
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChannelLogo(
                    url = logoUrl,
                    contentDescription = name,
                    name = name,
                    width = 60.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    MarqueeText(
                        text = name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        focused = contentFocused,
                    )
                    MarqueeText(
                        text = program?.let { "${it.title}  ·  ${TimeFormat.range(it.startUtc, it.endUtc)}" }
                            ?: stringResource(R.string.live_no_guide),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        focused = contentFocused,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    // The progress bar belongs to the programme line: it sits
                    // under the text and spans only the text column, not the
                    // whole row.
                    val progress = if (showProgress && program != null) program.progressAt(now) else 0f
                    if (progress > 0f) {
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp),
                        )
                    }
                }
            }
            if (quality != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = quality,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (onToggleFavourite != null) {
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = onToggleFavourite,
                    modifier = Modifier.tvFocusable(
                        RoundedCornerShape(8.dp),
                        borderColor = MaterialTheme.colorScheme.primary,
                    ),
                ) {
                    Icon(
                        imageVector = if (isFavourite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = stringResource(R.string.favourite_toggle),
                        tint = if (isFavourite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (onMapEpg != null) {
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = onMapEpg,
                    modifier = Modifier.tvFocusable(
                        RoundedCornerShape(8.dp),
                        borderColor = MaterialTheme.colorScheme.primary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = stringResource(R.string.epg_map_title),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (onManage != null) {
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = onManage,
                    modifier = Modifier.tvFocusable(
                        RoundedCornerShape(8.dp),
                        borderColor = MaterialTheme.colorScheme.primary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = stringResource(R.string.manage_channel_open),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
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
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .size(width = width, height = size)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val providerUrl = remember(url) { sanitizeImageUrl(url) }
        // Offline iptv-org index: a real logo by channel name when the panel's
        // own URL is missing or dead.
        val publicUrl = remember(name) { PublicLogoIndex.resolve(name) }
        var providerFailed by remember(providerUrl) { mutableStateOf(false) }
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

/** Looks up the programme on air for a stream inside a now-playing map. */
internal fun Stream.nowPlayingIn(programs: Map<String, EpgProgram>): EpgProgram? {
    val key = epgKey ?: return null
    return programs[EpgProgram.mapKey(playlistId, key)]
}
