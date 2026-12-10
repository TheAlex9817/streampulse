package com.iptvplayer.core.common

/**
 * How many live panes this device can decode at once.
 *
 * The limit is the Java heap class, which is the number Android publishes for
 * the app and the one that decides when the platform starts killing it: a 1 GB
 * box with a 192 MB heap cannot hold four 4K decoders and the bitmaps around
 * them. Multiview clamps the layout instead of letting the box die mid-match.
 */
object DeviceMemoryBudget {

    /** Twelve panes is the largest preset; below this the layout is reduced. */
    const val MAX_PANES = 12

    fun maxPanes(memoryClassMb: Int, isLowRam: Boolean): Int = when {
        isLowRam || memoryClassMb <= 128 -> 4
        memoryClassMb <= 256 -> 6
        else -> MAX_PANES
    }

    fun fits(panes: Int, memoryClassMb: Int, isLowRam: Boolean): Boolean =
        panes <= maxPanes(memoryClassMb, isLowRam)
}
