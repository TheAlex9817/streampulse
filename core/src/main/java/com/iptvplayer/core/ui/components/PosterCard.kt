package com.iptvplayer.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.iptvplayer.core.R
import com.iptvplayer.core.ui.modifier.tvFocusable

/** Artwork box: most providers cut posters to this portrait ratio. */
private const val POSTER_RATIO = 2f / 3f

/**
 * One movie or series in a grid: artwork or a placeholder icon, title and an
 * optional line of facts.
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
    val shape = RoundedCornerShape(16.dp)
    val context = LocalContext.current
    // Advanced parallax: Apple TV style. On focus the card lifts (scale), tilts
    // (rotationX/Y) and the artwork shifts in the opposite direction (depth).
    // A soft shadow grows underneath to sell the lift.
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.12f else 1f,
        animationSpec = tween(250),
        label = "scale",
    )
    val rotationX by animateFloatAsState(
        targetValue = if (focused) -6f else 0f,
        animationSpec = tween(250),
        label = "parallaxX",
    )
    val rotationY by animateFloatAsState(
        targetValue = if (focused) 6f else 0f,
        animationSpec = tween(250),
        label = "parallaxY",
    )
    val artShiftX by animateFloatAsState(
        targetValue = if (focused) -6f else 0f,
        animationSpec = tween(250),
        label = "artShiftX",
    )
    val artShiftY by animateFloatAsState(
        targetValue = if (focused) -6f else 0f,
        animationSpec = tween(250),
        label = "artShiftY",
    )
    val shadowElevation by animateFloatAsState(
        targetValue = if (focused) 24f else 0f,
        animationSpec = tween(250),
        label = "shadow",
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                this.scaleX = scale
                this.scaleY = scale
                this.rotationX = rotationX
                this.rotationY = rotationY
                this.shadowElevation = shadowElevation
                cameraDistance = 12f * density
                clip = false
            }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused?.invoke()
            }
            .tvFocusable(
                shape = shape,
                // The card already animates its own lift and tilt; the default
                // 1.1f here would compose to 1.23x and spill over neighbours.
                scale = 1f,
                borderColor = MaterialTheme.colorScheme.primary,
            )
            .clip(shape)
            .clickable(onClick = onClick)
            .padding(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(POSTER_RATIO)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow),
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
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = artShiftX
                            translationY = artShiftY
                        },
                    corner = 12.dp,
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
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = artShiftX
                            translationY = artShiftY
                        },
                )
            }
            if (onToggleFavourite != null) {
                androidx.compose.material3.IconButton(
                    onClick = onToggleFavourite,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(32.dp),
                ) {
                    Icon(
                        imageVector = if (isFavourite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = stringResource(R.string.favourite_toggle),
                        tint = if (isFavourite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp),
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp, start = 2.dp, end = 2.dp),
            )
        }
    }
}
