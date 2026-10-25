package com.iptvplayer.core.data.remote

import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.OkHttpClient

/**
 * Installs the [CertificatePolicy] on a client.
 *
 * The socket factory and the trust manager are set once, and both consult the
 * policy on every handshake, so one client serves the strict and the trusting
 * mode and the setting takes effect on the next connection instead of needing
 * a new client.
 *
 * It lives here, and not in the module that builds the client, because the
 * strict half is the security of every connection the app makes: it is worth
 * a test of its own.
 */
fun OkHttpClient.Builder.applyCertificatePolicy(policy: CertificatePolicy): OkHttpClient.Builder {
    val systemTrustManager = TrustManagerFactory
        .getInstance(TrustManagerFactory.getDefaultAlgorithm())
        .apply { init(null as KeyStore?) }
        .trustManagers
        .filterIsInstance<X509TrustManager>()
        .firstOrNull()
        ?: throw CertificateException("The system has no X509 trust manager")

    val policyTrustManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {
            // Nothing in the app asks the server for a certificate.
            if (policy.trustsEverything()) return
            systemTrustManager.checkClientTrusted(chain, authType)
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
            // The viewer accepted the risk, so the chain is not checked.
            if (policy.trustsEverything()) return
            systemTrustManager.checkServerTrusted(chain, authType)
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> =
            if (policy.trustsEverything()) {
                emptyArray()
            } else {
                systemTrustManager.acceptedIssuers
            }
    }

    val sslContext = SSLContext.getInstance("TLS")
    sslContext.init(null, arrayOf<TrustManager>(policyTrustManager), null)

    // The default verifier of OkHttp, kept for the strict mode.
    val systemHostnameVerifier = OkHttpClient.Builder().build().hostnameVerifier

    return sslSocketFactory(sslContext.socketFactory, policyTrustManager)
        .hostnameVerifier { hostname, session ->
            policy.verifyHostname(hostname, session, systemHostnameVerifier)
        }
}
