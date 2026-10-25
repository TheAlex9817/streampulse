package com.iptvplayer.core.data.remote

import com.iptvplayer.core.data.prefs.AppSettings
import java.lang.reflect.Proxy
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateExpiredException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSession
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CertificatePolicyTest {

    @Test
    fun `an unknown certificate is off by default`() {
        assertFalse(AppSettings().trustUnknownCertificates)
        assertFalse(CertificatePolicy().trustsEverything())
    }

    @Test
    fun `an expired certificate is recognised as untrusted`() {
        val error = SSLHandshakeException("Chain validation failed").apply {
            initCause(CertificateExpiredException("Certificate expired at Sun Oct 25"))
        }

        assertTrue(error.isUntrustedCertificate())
    }

    @Test
    fun `a missing trust anchor is recognised as untrusted`() {
        val error = SSLHandshakeException("Trust anchor for certification path not found")

        assertTrue(error.isUntrustedCertificate())
    }

    @Test
    fun `an unverified peer is recognised as untrusted`() {
        assertTrue(SSLPeerUnverifiedException("Hostname not verified").isUntrustedCertificate())
    }

    @Test
    fun `a path validator failure deep in the chain is recognised`() {
        val error = SSLHandshakeException("Handshake failed").apply {
            initCause(
                CertPathValidatorException(
                    "Could not validate certificate: current time outside the validity period",
                ),
            )
        }

        assertTrue(error.isUntrustedCertificate())
    }

    @Test
    fun `a protocol mismatch is not blamed on the certificate`() {
        assertFalse(SSLHandshakeException("Protocol version not supported").isUntrustedCertificate())
    }

    @Test
    fun `a hostname resolution failure is not blamed on the certificate`() {
        assertFalse(java.net.UnknownHostException("panel.example.com").isUntrustedCertificate())
    }

    @Test
    fun `the actionable message only appears while the policy is strict`() {
        val error = SSLPeerUnverifiedException("Hostname not verified")
        val policy = CertificatePolicy()

        assertTrue(policy.refusedHandshake(error))

        policy.set(true)

        assertFalse(policy.refusedHandshake(error))
    }

    @Test
    fun `a strict policy still asks the default verifier`() {
        val policy = CertificatePolicy()
        var asked = false

        val accepted = policy.verifyHostname("panel.example.com", session()) { _, _ ->
            asked = true
            false
        }

        assertTrue(asked)
        assertFalse(accepted)
    }

    @Test
    fun `a trusting policy accepts any hostname`() {
        val policy = CertificatePolicy()
        policy.set(true)
        var asked = false

        val accepted = policy.verifyHostname("panel.example.com", session()) { _, _ ->
            asked = true
            false
        }

        assertTrue(accepted)
        assertFalse("the default verifier is not consulted", asked)
    }

    /** The policy never touches the session; a hollow one is enough. */
    private fun session(): SSLSession = Proxy.newProxyInstance(
        SSLSession::class.java.classLoader,
        arrayOf(SSLSession::class.java),
    ) { _, _, _ -> null } as SSLSession
}
