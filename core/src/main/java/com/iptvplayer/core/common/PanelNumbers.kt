package com.iptvplayer.core.common

/**
 * Numbers as the panels send them.
 *
 * The same id arrives as `3`, `"3"` or `"3.0"` depending on the panel, and a
 * strict `toIntOrNull` silently drops the last two. Everything that reads a
 * numeric field from a provider goes through here, so the three clients cannot
 * disagree about what a channel id is.
 */
internal fun panelInt(raw: String?): Int? = raw?.trim()?.toDoubleOrNull()?.toInt()

/** The same, for fields that are really epoch seconds or byte counts. */
internal fun panelLong(raw: String?): Long? = raw?.trim()?.toDoubleOrNull()?.toLong()
