package com.iptvplayer.core.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.iptvplayer.core.R
import com.iptvplayer.core.ui.modifier.focusRing
import com.iptvplayer.core.ui.theme.AppMotion
import com.iptvplayer.core.ui.theme.AppRadius
import com.iptvplayer.core.ui.theme.AppSpacing

/** Artwork box: most providers cut posters to this portrait ratio. */
private const val POSTER_RATIO = 2f / 3f

/**
 * One movie or series in a grid: artwork, title and one line of facts.
 *
 * The card follows the design system: a tonal container with a hairline edge,
 * artwork at 2:3, and a focus state made of a 2 dp emerald ring plus a small lift.
 * No tilt and no parallax: the design's focus shift is 120 ms and stays flat, and
 * a twisting card in a grid of twelve is noise, not feedback.
 */
@Composable
fun PosterCard(
    title: String,
    posterUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    isFavourite: Boolean = false,
    onToggleFavourite: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(AppRadius.Lg)
    val context = LocalContext.current
    var focused by remember { mutableStateOf(false) }
    val lift by animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = tween(AppMotion.FocusShiftMs),
        label = "posterLift",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = lift
                scaleY = lift
                shadowElevation = if (focused) 20f else 0f
                cameraDistance = 12f * density
            }
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .focusRing(shape)
            .clickable(onClick = onClick)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused?.invoke()
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(POSTER_RATIO)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest),
            contentAlignment = Alignment.Center,
        ) {
            // A blank or dead artwork URL still gets an identifying tile: the
            // provider's covers are often 404, and a coloured initial reads as
            // intentional where a grey icon reads as broken.
            val safeUrl = remember(posterUrl) { com.iptvplayer.core.common.sanitizeImageUrl(posterUrl) }
            var artFailed by remember(safeUrl) { mutableStateOf(false) }
            if (safeUrl.isNullOrBlank() || artFailed) {
                GeneratedLogo(
                    name = title,
                    modifier = Modifier.fillMaxSize(),
                    corner = AppRadius.Lg,
                    fontSize = 34.sp,
                )
            } else {
                AsyncImage(
                    model = coil.request.ImageRequest.Builder(context)
                        .data(safeUrl)
                        .crossfade(250)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onError = { _ -> artFailed = true },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (onToggleFavourite != null) {
                // A quiet round badge, not a Material button: it must not
                // compete with the artwork.
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(AppSpacing.Sm)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.86f))
                        .clickable(onClick = onToggleFavourite),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isFavourite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = stringResource(R.string.favourite_toggle),
                        tint = if (isFavourite) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        Column(modifier = Modifier.padding(AppSpacing.Md)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(AppSpacing.Xs))
                MonoLabel(
                    text = subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
