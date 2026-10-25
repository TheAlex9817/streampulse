package com.iptvplayer.core.data.remote

import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * The policy against a real handshake.
 *
 * The server presents a certificate nobody signed, which is the situation of
 * half the panels out there. The strict half of the policy has to refuse it,
 * and the trusting half has to let it through.
 */
class TlsPolicyTest {

    private lateinit var server: MockWebServer
    private lateinit var policy: CertificatePolicy

    @Before
    fun setUp() {
        val certificate = HeldCertificate.Builder()
            .commonName("panel.example.com")
            .addSubjectAlternativeName("localhost")
            .build()
        val serverCertificates = HandshakeCertificates.Builder()
            .heldCertificate(certificate)
            .build()
        server = MockWebServer()
        server.useHttps(serverCertificates.sslSocketFactory(), false)
        server.start()

        policy = CertificatePolicy()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `a strict policy refuses a certificate nobody signed`() {
        server.enqueue(MockResponse().setBody("secret"))

        try {
            client().newCall(request()).execute().close()
            fail("The handshake should not have been trusted")
        } catch (e: IOException) {
            assertTrue(
                "The failure should be named as a certificate one, not ${e::class.java.simpleName}",
                e.isUntrustedCertificate(),
            )
            assertTrue(policy.refusedHandshake(e))
        }
    }

    @Test
    fun `a trusting policy lets it through`() {
        server.enqueue(MockResponse().setBody("secret"))
        policy.set(true)

        val response = client().newCall(request()).execute()

        response.use {
            assertEquals(200, it.code)
            assertEquals("secret", it.body?.string())
        }
    }

    @Test
    fun `turning the trust off closes the door again`() {
        server.enqueue(MockResponse().setBody("secret"))
        policy.set(true)
        client().newCall(request()).execute().close()

        policy.set(false)
        server.enqueue(MockResponse().setBody("secret"))

        try {
            client().newCall(request()).execute().close()
            fail("The handshake should have been refused again")
        } catch (e: IOException) {
            assertTrue(e.isUntrustedCertificate())
        }
    }

    private fun client(): OkHttpClient =
        OkHttpClient.Builder().applyCertificatePolicy(policy).build()

    private fun request(): Request =
        Request.Builder().url(server.url("/playlist")).build()
}
