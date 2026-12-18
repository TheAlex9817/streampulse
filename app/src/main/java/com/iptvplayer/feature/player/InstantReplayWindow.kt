@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.iptvplayer.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.iptvplayer.R as AppR
import com.iptvplayer.core.ui.components.MonoLabel
import com.iptvplayer.core.ui.modifier.tvFocusable
import com.iptvplayer.core.ui.theme.AppRadius
import com.iptvplayer.core.ui.theme.MinimumTouchTarget
import kotlinx.coroutines.flow.StateFlow

/**
 * The muted secondary window of an instant replay.
 *
 * It is presentation only: the presenter owns the replay player and decides
 * when the window is over, so closing here is one callback and never touches
 * the live picture. The close action is a real focus target, reachable with a
 * D-pad on TV and with a finger on a phone.
 */
@Composable
fun InstantReplayWindow(
    seconds: Int,
    player: Player,
    positionFlow: StateFlow<Long>,
    startMs: Long,
    endMs: Long,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val position by positionFlow.collectAsStateWithLifecycle()
    val span = (endMs - startMs).coerceAtLeast(1L)
    val progress = ((position - startMs).toFloat() / span).coerceIn(0f, 1f)
    val shape = RoundedCornerShape(AppRadius.Md)
    Surface(
        color = Color.Black.copy(alpha = 0.92f),
        shape = shape,
        modifier = modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(Color.Black),
            ) {
                AndroidView(
                    factory = { context ->
                        PlayerView(context).apply {
                            useController = false
                            keepScreenOn = true
                            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                            // The live surface behind keeps the keys.
                            isFocusable = false
                            isFocusableInTouchMode = false
                        }
                    },
                    update = { view ->
                        if (view.player !== player) view.player = player
                        view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    },
                    onRelease = { view -> view.player = null },
                    modifier = Modifier.fillMaxSize(),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent),
                            ),
                        )
                        .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 6.dp),
                ) {
                    MonoLabel(
                        text = stringResource(AppR.string.instant_replay_window_title, seconds),
                        color = Color.White,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            // A phone finger and a TV focus ring both need the
                            // full touch target, not a 40 dp icon button.
                            .size(MinimumTouchTarget)
                            .tvFocusable(
                                CircleShape,
                                borderColor = MaterialTheme.colorScheme.primary,
                            ),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(AppR.string.instant_replay_close),
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            LinearProgressIndicator(
                progress = { progress },
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
