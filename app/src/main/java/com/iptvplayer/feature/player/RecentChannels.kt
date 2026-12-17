package com.iptvplayer.feature.player

import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind

/** How many previous live channels the recent carousel keeps per profile and playlist. */
internal const val RECENT_CHANNEL_LIMIT = 8

/**
 * Session-only memory of previous live channels.
 *
 * Entries are scoped by profile and playlist, stored most recent first, unique
 * and capped; the channel currently being watched never appears in [previous].
 * Nothing here is persisted: the app-scoped playback session owns one instance.
 */
internal class RecentChannels(private val limit: Int = RECENT_CHANNEL_LIMIT) {
    private data class Scope(val profileId: Long, val playlistId: Long)

    private val previousByScope = HashMap<Scope, List<Long>>()
    private val currentByScope = HashMap<Scope, Long>()

    fun record(profileId: Long, playlistId: Long, streamId: Long) {
        val scope = Scope(profileId, playlistId)
        val history = buildList {
            currentByScope[scope]?.takeIf { it != streamId }?.let(::add)
            addAll(previousByScope[scope].orEmpty())
        }
            .filterNot { it == streamId }
            .distinct()
            .take(limit.coerceAtLeast(0))
        previousByScope[scope] = history
        currentByScope[scope] = streamId
    }

    /** Previous channels, most recent first, unique and without [excluding]. */
    fun previous(profileId: Long, playlistId: Long, excluding: Long? = null): List<Long> =
        previousByScope[Scope(profileId, playlistId)]
            .orEmpty()
            .filterNot { it == excluding }
            .distinct()
            .take(limit.coerceAtLeast(0))

    fun clear() {
        previousByScope.clear()
        currentByScope.clear()
    }
}

/**
 * Mirrors the live TV policy: hidden streams never pass, and a locked category
 * stays out while a parental PIN is configured and the session has not been
 * unlocked. Unknown or failed checks are handled by the caller as fail-closed.
 */
internal fun permittedLiveChannel(
    stream: Stream,
    lockedCategoryIds: Set<Long>,
    hasPin: Boolean,
    categoriesUnlocked: Boolean,
): Boolean {
    if (stream.kind != StreamKind.LIVE || stream.hidden) return false
    if (hasPin && !categoriesUnlocked && stream.categoryId in lockedCategoryIds) return false
    return true
}
