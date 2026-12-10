package com.iptvplayer.core.common

/**
 * How many live panes the device and the subscription together can carry.
 *
 * Two independent ceilings meet in multiview: the heap the app may use (see
 * [DeviceMemoryBudget]) and the concurrent streams the provider sold. The
 * provider one is a hard refusal at play time, so the mosaic is sized to the
 * smaller of the two before opening anything.
 */
object MultiviewCapacity {

    /** Provider declarations are summed: two lines of 2 allow 4 panes. */
    fun providerLimit(maxConnectionsPerPlaylist: List<Int?>): Int? {
        val declared = maxConnectionsPerPlaylist.filterNotNull().filter { it > 0 }
        return if (declared.isEmpty()) null else declared.sum()
    }

    fun panes(heapPanes: Int, providerPanes: Int?): Int =
        if (providerPanes == null || providerPanes <= 0) heapPanes else minOf(heapPanes, providerPanes)
}
