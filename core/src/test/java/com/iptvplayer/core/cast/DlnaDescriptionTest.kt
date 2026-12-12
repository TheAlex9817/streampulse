package com.iptvplayer.core.cast

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * One SSDP location becomes a renderer: the name, the UDN and the absolute
 * control URL the app will call.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DlnaDescriptionTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun description(controlUrl: String) = """
        <?xml version="1.0"?>
        <root xmlns="urn:schemas-upnp-org:device-1-0">
          <device>
            <friendlyName>Living Room TV</friendlyName>
            <UDN>uuid:renderer-1</UDN>
            <serviceList>
              <service>
                <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                <controlURL>$controlUrl</controlURL>
              </service>
            </serviceList>
          </device>
        </root>
    """.trimIndent()

    @Test
    fun `a description becomes a renderer with an absolute control url`() {
        server.enqueue(MockResponse().setBody(description("/upnp/control/avt")))

        val device = DlnaDiscovery().parseDevice(server.url("/description.xml").toString())

        assertEquals("Living Room TV", device?.friendlyName)
        assertEquals("uuid:renderer-1", device?.udn)
        assertEquals(server.url("/upnp/control/avt").toString(), device?.controlUrl)
    }

    @Test
    fun `a device without AVTransport is not a renderer`() {
        server.enqueue(
            MockResponse().setBody(
                description("/upnp/control/avt").replace("AVTransport", "RenderingControl"),
            ),
        )

        assertNull(DlnaDiscovery().parseDevice(server.url("/description.xml").toString()))
    }
}
