package com.iptvplayer.feature.live

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.iptvplayer.R
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.modifier.tvFocusable

/**
 * One row of the channel list: number, logo, name and what is on air right now.
 *
 * The row is deliberately dense — a playlist can hold thousands of channels and
 * the user needs to scan them fast.
 *
 * On TV the main content (logo + name + programme) is one focusable element that
 * plays the channel, while the star and EPG-map buttons are separate focusable
 * elements so D-pad navigation can reach them. On touch the whole row still
 * behaves as a single tappable surface.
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
) = ChannelRow(
    name = stream.displayName,
    logoUrl = stream.logoUrl,
    channelNumber = stream.channelNumber,
    program = program,
    onClick = onClick,
    modifier = modifier,
    highlighted = highlighted,
    showProgress = showProgress,
    onMapEpg = onMapEpg?.let { cb -> { cb(stream) } },
    isFavourite = isFavourite,
    onToggleFavourite = onToggleFavourite,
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
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (channelNumber != null) {
                Text(
                    text = channelNumber.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(40.dp),
                )
            }
            // Main content: focusable + clickable for playing the channel.
            Row(
                modifier = Modifier
                    .weight(1f)
                    .tvFocusable(shape = shape, borderColor = MaterialTheme.colorScheme.primary)
                    .clickable(onClick = onClick),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChannelLogo(
                    url = logoUrl,
                    contentDescription = name,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = program?.let { "${it.title}  ·  ${TimeFormat.range(it.startUtc, it.endUtc)}" }
                            ?: stringResource(R.string.live_no_guide),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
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
        }
        if (showProgress && program != null && program.progressAt(now) > 0f) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { program.progressAt(now) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            )
        }
    }
}

@Composable
fun ChannelLogo(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 44.dp,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNullOrBlank()) {
            Icon(
                imageVector = Icons.Outlined.LiveTv,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(size * 0.55f),
            )
        } else {
            AsyncImage(
                model = url,
                contentDescription = contentDescription,
                modifier = Modifier.size(size),
            )
        }
    }
}

/** Looks up the programme on air for a stream inside a now-playing map. */
internal fun Stream.nowPlayingIn(programs: Map<String, EpgProgram>): EpgProgram? {
    val key = epgKey ?: return null
    return programs[EpgProgram.mapKey(playlistId, key)]
}
