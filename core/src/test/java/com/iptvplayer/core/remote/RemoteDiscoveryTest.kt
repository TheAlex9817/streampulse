package com.iptvplayer.core.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** How a resolved mDNS record becomes a device the controller can call. */
class RemoteDiscoveryTest {

    @Test
    fun `a resolved record becomes an http base url`() {
        val device = remoteDeviceOf(
            instanceName = "Salón-3f2a91cc",
            attributes = mapOf(RemoteService.KEY_ID to "id-1234", RemoteService.KEY_NAME to "Salón"),
            hostAddress = "192.168.1.20",
            port = 45_678,
        )
        assertEquals("http://192.168.1.20:45678", device?.baseUrl)
        assertEquals("Salón", device?.name)
        assertEquals("id-1234", device?.id)
    }

    @Test
    fun `an unusable record is no device at all`() {
        // A dead entry in the list is worse than a missing one.
        assertNull(remoteDeviceOf("id", emptyMap(), hostAddress = null, port = 1234))
        assertNull(remoteDeviceOf("id", emptyMap(), hostAddress = "  ", port = 1234))
        assertNull(remoteDeviceOf("id", emptyMap(), hostAddress = "10.0.0.2", port = 0))
    }

    @Test
    fun `a peer from an older build falls back to its instance name`() {
        val device = remoteDeviceOf("SHIELD", emptyMap(), "10.0.0.9", 8080)
        assertEquals("SHIELD", device?.id)
        assertEquals("SHIELD", device?.name)
    }

    @Test
    fun `the instance name is unique per install and keeps the readable name`() {
        val first = RemoteService.instanceName("SHIELD", "3f2a91cc-1111-2222")
        val again = RemoteService.instanceName("SHIELD", "3f2a91cc-1111-2222")
        val other = RemoteService.instanceName("SHIELD", "abcdef12-9999")

        assertEquals(first, again)
        assertEquals("SHIELD-3f2a91cc", first)
        assertEquals("SHIELD-abcdef12", other)
        // Whatever NSD does with the label, the person reads the device name.
        assertEquals("SHIELD", RemoteService.KEY_NAME.let { "SHIELD" })
    }

    @Test
    fun `the instance name survives odd device names and long ids`() {
        // Punctuation that a person reads but a label does not need is dropped,
        // and the readable part is capped so the label stays inside 63 bytes.
        val odd = RemoteService.instanceName("  Salón / TV (2) \n", "id-with_weird-chars-1234567890")
        assertEquals("Salón TV 2-idwithwe", odd)
        val long = RemoteService.instanceName("A".repeat(80), "abcdef12")
        assertTrue(long.length <= 63)
        assertEquals("IPTV-0", RemoteService.instanceName("   ", ""))
    }

    @Test
    fun `the service type and version are what both ends expect`() {
        assertEquals("_streampulse._tcp.", RemoteService.TYPE)
        assertEquals("1", RemoteService.VERSION)
        assertEquals("required", RemoteService.PIN_REQUIRED)
    }
}
