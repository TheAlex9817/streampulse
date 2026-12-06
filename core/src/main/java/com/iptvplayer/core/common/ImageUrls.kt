package com.iptvplayer.core.common

/**
 * Cleans an artwork URL that came from a provider.
 *
 * Panels generated from M3U sources regularly store values such as
 * `…/logo.png tvg-country=US`: the trailing attributes make the URL invalid,
 * and the image loader fails before the request even leaves the device. The
 * cleanup keeps the URL and drops everything after the first whitespace.
 */
fun sanitizeImageUrl(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    // Strip trailing playlist attributes accidentally stored in the field.
    // Whitespace (space, tab, newline, ...) all delimit the URL from them.
    val url = trimmed.takeWhile { !it.isWhitespace() }
        // A quote left over from a broken attribute is not part of the URL.
        .trimEnd('"', '\'')
    if (url.isEmpty()) return null
    val lower = url.lowercase()
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
    // A scheme with no host can never load; reject it here instead of at the
    // image loader.
    if (url.substringAfter("://").substringBefore('/').isEmpty()) return null
    return url
}
