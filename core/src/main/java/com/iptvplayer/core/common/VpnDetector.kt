package com.iptvplayer.core.common

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/** Detects whether a VPN is currently active. */
object VpnDetector {
    fun isActive(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }
}
