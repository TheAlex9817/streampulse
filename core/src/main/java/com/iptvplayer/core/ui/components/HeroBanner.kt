package com.iptvplayer.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.theme.AppRadius
import com.iptvplayer.core.ui.theme.AppSpacing
import com.iptvplayer.core.ui.theme.LocalIsTv

/**
 * The featured banner at the top of a catalogue screen, Apple TV style.
 *
 * The artwork is shown **fitted** on the right instead of stretched across the
 * whole banner: providers mix portrait posters with square logos, and cropping or
 * stretching them looks broken. Text and the play action sit on the left over a
 * dark gradient, which keeps them readable whatever the artwork is.
 */
@Composable
fun HeroBanner(
    stream: Stream,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 220.dp,
    subtitle: String? = null,
    /** Overrides the provider artwork, e.g. a TMDB poster resolved on the fly. */
    posterUrl: String? = null,
    /** Measured or estimated picture, shown as the mono badge of the hero. */
    quality: String? = null,
) {
    val shape = RoundedCornerShape(AppRadius.Xxl)
    val context = LocalContext.current
    val isTv = LocalIsTv.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            // The height is a floor: a long title or the television type scale
            // grows the banner instead of clipping the Play action.
            .heightIn(min = height)
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                        MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ),
            ),
    ) {
        // Artwork: fitted, anchored to the right, fading into the background.
        // It matches the banner size instead of driving it, so the text column
        // decides the natural height above the floor.
        Box(modifier = Modifier.matchParentSize()) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .fillMaxWidth(0.45f)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.25f),
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                // A blank or dead artwork keeps the banner identified instead of
                // leaving an empty grey box.
                val safeUrl = remember(posterUrl, stream.effectiveLogoUrl) {
                    com.iptvplayer.core.common.sanitizeImageUrl(posterUrl ?: stream.effectiveLogoUrl)
                }
                var artFailed by remember(safeUrl) { mutableStateOf(false) }
                // A dead artwork leaves the tonal panel alone: a giant initials
                // tile across 45 % of the banner reads as a rendering bug, not as
                // artwork.
                if (!safeUrl.isNullOrBlank() && !artFailed) {
                    val artworkRequest = remember(context, safeUrl) {
                        coil3.request.ImageRequest.Builder(context)
                            .data(safeUrl)
                            .build()
                    }
                    AsyncImage(
                        model = artworkRequest,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        onError = { _ -> artFailed = true },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 12.dp),
                    )
                }
            }
        }
        // Scrim so the text stays readable over bright artwork.
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(
                    horizontal = AppSpacing.Lg,
                    vertical = if (isTv) AppSpacing.Sm else AppSpacing.Md,
                ),
            verticalArrangement = Arrangement.spacedBy(if (isTv) AppSpacing.Xs else AppSpacing.Sm),
        ) {
            // Facts first, title second: the badge and the genre tell the viewer
            // what kind of thing this is before they read the name.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
            ) {
                if (quality != null) {
                    MonoTag(text = quality)
                }
                if (subtitle != null) {
                    MonoLabel(text = subtitle)
                }
            }
            Text(
                text = stream.displayName,
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(420.dp),
            )
            PillButton(
                label = stringResource(R.string.action_play),
                icon = Icons.Filled.PlayArrow,
                tone = PillTone.Primary,
                onClick = onPlay,
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
}
