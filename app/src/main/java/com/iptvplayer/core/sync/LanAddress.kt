package com.iptvplayer.core.sync

import java.net.Inet4Address
import java.util.Collections
import java.net.NetworkInterface

/** The IPv4 address the rest of the house can reach, or null when offline. */
object LanAddress {

    fun localIpv4(): String? = runCatching {
        Collections.list(NetworkInterface.getNetworkInterfaces())
            .filter { it.isUp && !it.isLoopback }
            .filterNot { it.name.startsWith("tun") || it.name.startsWith("ppp") || it.name.startsWith("rmnet") }
            .sortedByDescending { it.name.startsWith("wlan") || it.name.startsWith("eth") }
            .flatMap { Collections.list(it.inetAddresses) }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress && !it.isLoopbackAddress }
            ?.hostAddress
    }.getOrNull()
}
