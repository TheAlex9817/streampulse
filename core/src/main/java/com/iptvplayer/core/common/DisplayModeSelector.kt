package com.iptvplayer.core.common

/** One display mode, as the system reports it. */
data class DisplayMode(
    val id: Int,
    val width: Int,
    val height: Int,
    val refreshRate: Float,
)

/**
 * Chooses the display mode that best matches a stream's frame rate.
 *
 * The panel refreshes at a fixed rate (often 59.94 Hz), so 25 fps content is
 * shown with 3:2 pulldown judder. Asking the window for a mode whose refresh is
 * an exact multiple of the content rate (50 Hz for 25 fps, 24 for 24 fps) is
 * what television players do to remove it.
 */
object DisplayModeSelector {

    /** Common broadcast rates, so a measured 29,8 fps still matches 30. */
    private val STANDARD_RATES = listOf(23.976f, 24f, 25f, 29.97f, 30f, 50f, 59.94f, 60f)

    fun snap(fps: Float): Float =
        STANDARD_RATES
            .map { it to kotlin.math.abs(it - fps) }
            .filter { it.second <= 1.5f }
            .minByOrNull { it.second }
            ?.first
            ?: fps

    /**
     * The best mode for [fps], keeping the current resolution when possible.
     * Returns null when there is nothing better to ask for.
     */
    fun best(fps: Float, currentWidth: Int, currentHeight: Int, modes: List<DisplayMode>): DisplayMode? {
        if (fps <= 0f || modes.isEmpty()) return null
        val target = snap(fps)
        val sameSize = modes.filter { it.width == currentWidth && it.height == currentHeight }
        val candidates = sameSize.ifEmpty { modes }

        val scored = candidates
            .filter { it.refreshRate > 0f }
            .map { mode ->
                val ratio = mode.refreshRate / target
                val whole = Math.round(ratio).coerceAtLeast(1)
                Triple(mode, whole, kotlin.math.abs(ratio - whole))
            }

        // Exact matching is what other players do (24 on 24, 25 on 25, 30 on
        // 30). Doubling is the next best if the exact rate is not offered.
        val exact = scored.filter { it.third <= 0.02f }
        if (exact.isNotEmpty()) {
            return (exact.firstOrNull { it.second == 1 }
                ?: exact.firstOrNull { it.second == 2 }
                ?: exact.minByOrNull { it.second })?.first
        }
        return scored.minWithOrNull(compareBy({ it.third }, { it.first.refreshRate }))?.first
    }
}
