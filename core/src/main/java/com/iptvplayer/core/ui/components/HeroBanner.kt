package com.iptvplayer.core.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.theme.AppRadius
import com.iptvplayer.core.ui.theme.AppSpacing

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
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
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
            if (safeUrl.isNullOrBlank() || artFailed) {
                GeneratedLogo(
                    name = stream.displayName,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(vertical = 20.dp, horizontal = 24.dp),
                    corner = 16.dp,
                    fontSize = 52.sp,
                )
            } else {
                AsyncImage(
                    model = coil.request.ImageRequest.Builder(context)
                        .data(safeUrl)
                        .crossfade(250)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    onError = { _ -> artFailed = true },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(vertical = 12.dp),
                )
            }
        }
        // Scrim so the text stays readable over bright artwork.
        Box(
            modifier = Modifier
                .fillMaxSize()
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
                .padding(AppSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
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
            )
        }
    }
}
