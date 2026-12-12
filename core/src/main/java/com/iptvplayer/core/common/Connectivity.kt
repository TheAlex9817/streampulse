package com.iptvplayer.core.common

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * Whether the device has a network that actually reaches the internet.
 *
 * A stream that fails because the television lost its connection is not a broken
 * link: telling the viewer "playback failed" and offering another source sends
 * them looking in the wrong place. The check asks the platform for a *validated*
 * network, which is the same signal Android uses for its own "no internet" hint.
 */
object Connectivity {

    fun isOnline(context: Context): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE)
            as? ConnectivityManager ?: return true
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
