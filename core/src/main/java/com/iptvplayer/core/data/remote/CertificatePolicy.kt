package com.iptvplayer.core.data.remote

import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSession
import java.security.cert.CertPathBuilderException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException

/**
 * Whether an untrusted TLS certificate is accepted.
 *
 * Many IPTV panels serve a self-signed, expired or misconfigured certificate,
 * and the app cannot talk to them at all unless the handshake is allowed to
 * pass. The flag is read on every handshake, so one client serves both modes
 * and the setting takes effect without rebuilding anything.
 *
 * **What it costs**: the certificate is the only thing standing between the
 * viewer and somebody in the middle reading the credentials of the panel, so
 * this is off unless the viewer turns it on.
 */
@Singleton
class CertificatePolicy @Inject constructor() {

    @Volatile
    private var trustUnknown: Boolean = false

    fun set(value: Boolean) {
        trustUnknown = value
    }

    /** True while the policy accepts a certificate nobody signed. */
    fun trustsEverything(): Boolean = trustUnknown

    /** Lets the caller ask the policy about a hostname without owning the flag. */
    fun verifyHostname(hostname: String, session: SSLSession, fallback: HostnameVerifier): Boolean =
        if (trustUnknown) true else fallback.verify(hostname, session)
}

/**
 * The message of a handshake the policy refuses.
 *
 * It names the setting, because "the certificate is not trusted" alone leaves
 * the viewer with no way forward.
 */
fun sslFailureMessage(): String =
    "The certificate of this provider is not trusted. If you trust it, turn on \"trust unknown certificates\" in Settings."

/**
 * Whether the policy itself is what stopped the connection.
 *
 * A handshake can also fail for reasons the setting cannot fix, and offering
 * the setting then would send the viewer in the wrong direction.
 */
fun CertificatePolicy.refusedHandshake(error: Throwable): Boolean =
    !trustsEverything() && error.isUntrustedCertificate()

/** True when a certificate in the chain is the reason the handshake failed. */
fun Throwable.isUntrustedCertificate(): Boolean {
    // OkHttp 5 aggregates the failure of every route it tried, so a rejected
    // certificate can be a suppressed sibling of the connection error that
    // ends up being thrown. Both lists are walked, with a boundary so a
    // pathological chain cannot make this cost anything.
    val pending = ArrayDeque<Throwable>()
    pending.addLast(this)
    var visited = 0
    while (pending.isNotEmpty() && visited < 16) {
        val current = pending.removeFirst()
        visited++
        when (current) {
            is SSLPeerUnverifiedException,
            is CertificateException,
            is CertPathValidatorException,
            is CertPathBuilderException,
            -> return true
            is javax.net.ssl.SSLHandshakeException -> {
                val text = current.message.orEmpty()
                if (text.contains("trust", ignoreCase = true) ||
                    text.contains("certif", ignoreCase = true)
                ) {
                    return true
                }
            }
        }
        current.cause?.let(pending::addLast)
        current.suppressed.forEach(pending::addLast)
    }
    return false
}
