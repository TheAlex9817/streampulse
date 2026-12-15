package com.iptvplayer.core.sync

import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.security.SecureRandom

/** An unguessable path token for a LAN server: 32 lowercase hex characters. */
internal fun lanToken(): String {
    val bytes = ByteArray(16)
    SecureRandom().nextBytes(bytes)
    return bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

/**
 * Binds a one-shot LAN server to [ip], falling back to all interfaces when the
 * TV network stack refuses the interface address.
 */
internal fun bindLanSocket(ip: String, backlog: Int): ServerSocket? =
    runCatching {
        ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(InetAddress.getByName(ip), 0), backlog)
        }
    }.getOrElse {
        runCatching { ServerSocket(0) }.getOrNull()
    }
