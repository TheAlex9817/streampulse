package com.iptvplayer.feature.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iptvplayer.R as AppR
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.ui.components.MonoLabel
import com.iptvplayer.core.ui.modifier.tvFocusable
import com.iptvplayer.core.ui.theme.AppRadius
import com.iptvplayer.core.ui.theme.AppSpacing
import com.iptvplayer.feature.guide.spoilerTitle
import com.iptvplayer.feature.player.permittedLiveChannel

/** One future programme shown for a channel that matters to the current profile. */
data class LiveHomeUpcoming(
    val channel: Stream,
    val program: EpgProgram,
)

/**
 * The personalised Live entry: the channel to continue, the profile's permitted
 * favourites and the next relevant programmes of those channels.
 *
 * It is intentionally a value the view model publishes, not a query the screen
 * runs: hidden channels and locked groups are already removed with the same
 * [permittedLiveChannel] policy the player uses.
 */
data class LiveHomeState(
    val profileId: Long = 0L,
    val resume: Stream? = null,
    val favourites: List<Stream> = emptyList(),
    val upcoming: List<LiveHomeUpcoming> = emptyList(),
) {
    val isEmpty: Boolean
        get() = resume == null && favourites.isEmpty() && upcoming.isEmpty()

    /**
     * The same home with every channel re-checked against the current
     * permission. The view model already filters what it publishes; this
     * guards the frame between a relock and the refreshed state.
     */
    fun filtered(isPermitted: (Stream) -> Boolean): LiveHomeState = copy(
        resume = resume?.takeIf(isPermitted),
        favourites = favourites.filter(isPermitted),
        upcoming = upcoming.filter { isPermitted(it.channel) },
    )
}

/**
 * Bounds and selection rules of the Live home. A large playlist never turns the
 * home into a scan: favourites and upcoming programmes are capped, and upcoming
 * EPG is only asked for the channels already shown in the home.
 */
object LiveHomePolicy {
    const val MAX_FAVOURITES = 8
    const val MAX_UPCOMING = 6
    const val MAX_UPCOMING_CHANNELS = 4
    const val UPCOMING_WINDOW_MS = 3 * 60 * 60 * 1000L

    fun permitted(
        streams: List<Stream>,
        lockedCategoryIds: Set<Long>,
        hasPin: Boolean,
        categoriesUnlocked: Boolean,
    ): List<Stream> = streams
        .filter { permittedLiveChannel(it, lockedCategoryIds, hasPin, categoriesUnlocked) }
        .distinctBy { it.id }
        .take(MAX_FAVOURITES)

    fun upcoming(
        channels: List<Stream>,
        programs: Map<Long, List<EpgProgram>>,
        nowUtc: Long,
        windowMs: Long = UPCOMING_WINDOW_MS,
        limit: Int = MAX_UPCOMING,
    ): List<LiveHomeUpcoming> {
        val endUtc = nowUtc + windowMs
        return channels
            .distinctBy { it.id }
            .take(MAX_UPCOMING_CHANNELS)
            .asSequence()
            .flatMap { channel ->
                programs[channel.id].orEmpty()
                    .asSequence()
                    .filter { it.startUtc > nowUtc && it.startUtc < endUtc }
                    .map { LiveHomeUpcoming(channel, it) }
            }
            .sortedWith(compareBy({ it.program.startUtc }, { it.channel.displayName }))
            .distinctBy { it.channel.id to it.program.startUtc }
            .take(limit.coerceAtLeast(0))
            .toList()
    }
}

/**
 * Compact horizontal entry for the channels of the active profile. It renders
 * nothing when the home has no personal data, so a fresh installation keeps the
 * existing static spotlight and grid exactly as before.
 */
@Composable
internal fun LiveHomeRow(
    home: LiveHomeState,
    onOpen: (Stream) -> Unit,
    modifier: Modifier = Modifier,
    nowPlaying: Map<String, EpgProgram> = emptyMap(),
) {
    if (home.isEmpty) return
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = AppSpacing.Xs),
    ) {
        MonoLabel(
            text = stringResource(AppR.string.live_home_title),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 2.dp),
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
            contentPadding = PaddingValues(end = AppSpacing.Md),
        ) {
            home.resume?.let { stream ->
                item(key = "resume-${stream.id}") {
                    LiveHomeCard(
                        stream = stream,
                        eyebrow = stringResource(AppR.string.live_home_continue),
                        title = liveNowTitle(stream, nowPlaying),
                        subtitle = stream.displayName,
                        onClick = { onOpen(stream) },
                    )
                }
            }
            items(home.favourites, key = { "favourite-${it.id}" }) { stream ->
                LiveHomeCard(
                    stream = stream,
                    eyebrow = stringResource(AppR.string.live_home_favourite),
                    title = liveNowTitle(stream, nowPlaying),
                    subtitle = stream.displayName,
                    onClick = { onOpen(stream) },
                )
            }
            items(home.upcoming, key = { "upcoming-${it.channel.id}-${it.program.startUtc}" }) { next ->
                LiveHomeCard(
                    stream = next.channel,
                    eyebrow = stringResource(
                        AppR.string.live_home_next,
                        TimeFormat.time(next.program.startUtc),
                    ),
                    title = spoilerTitle(next.program.title),
                    subtitle = next.channel.displayName,
                    onClick = { onOpen(next.channel) },
                )
            }
        }
    }
}

@Composable
private fun LiveHomeCard(
    stream: Stream,
    eyebrow: String,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(AppRadius.Lg)
    Row(
        modifier = modifier
            .width(220.dp)
            .defaultMinSize(minHeight = 64.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .tvFocusable(shape, scale = 1f, borderColor = MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpacing.Sm, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChannelLogo(
            url = stream.effectiveLogoUrl,
            contentDescription = null,
            name = stream.displayName,
            size = 36.dp,
        )
        Spacer(Modifier.width(AppSpacing.Sm))
        Column(modifier = Modifier.weight(1f)) {
            MonoLabel(
                text = eyebrow,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The channel's on-air title, masked while anti-spoiler is on. */
@Composable
private fun liveNowTitle(stream: Stream, nowPlaying: Map<String, EpgProgram>): String {
    val program = stream.nowPlayingIn(nowPlaying) ?: return stream.displayName
    return spoilerTitle(program.title)
}
