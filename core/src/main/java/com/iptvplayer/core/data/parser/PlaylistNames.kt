package com.iptvplayer.core.data.parser

/** Best-effort display name for a stream that only has a URL. */
internal fun nameFromStreamUrl(url: String): String {
    val tail = url.substringBefore('?').trimEnd('/').substringAfterLast('/')
    return tail.substringBeforeLast('.').ifBlank { url }
}
