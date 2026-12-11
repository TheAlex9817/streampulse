package com.iptvplayer.core.common

/**
 * Runs [block] and swallows any failure.
 *
 * `runCatching` is for callers that read the `Result`, and Kotlin 2.5 warns when
 * the result is dropped, because dropping it hides whether the attempt worked.
 * Some attempts are genuinely best-effort — a SAX feature an older parser does
 * not know, a picture-in-picture request a device refuses, a focus request on a
 * screen that is going away — so this names the intent instead of the mechanism.
 *
 * It catches [Throwable] on purpose: it keeps the exact behaviour of the
 * `runCatching` calls it replaces.
 */
inline fun bestEffort(block: () -> Unit) {
    try {
        block()
    } catch (_: Throwable) {
        // Intentional: the caller has already decided the failure is not actionable.
    }
}
