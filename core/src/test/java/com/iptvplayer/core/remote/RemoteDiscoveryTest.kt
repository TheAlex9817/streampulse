package com.iptvplayer.core.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** How a resolved mDNS record becomes a device the controller can call. */
class RemoteDiscoveryTest {

    @Test
    fun `a resolved record becomes an http base url`() {
        val device = remoteDeviceOf(
            id = "Salón._streampulse._tcp.",
            name = "Salón",
            hostAddress = "192.168.1.20",
            port = 45_678,
        )
        assertEquals("http://192.168.1.20:45678", device?.baseUrl)
        assertEquals("Salón", device?.name)
    }

    @Test
    fun `an unusable record is no device at all`() {
        // A dead entry in the list is worse than a missing one.
        assertNull(remoteDeviceOf("id", "name", hostAddress = null, port = 1234))
        assertNull(remoteDeviceOf("id", "name", hostAddress = "  ", port = 1234))
        assertNull(remoteDeviceOf("id", "name", hostAddress = "10.0.0.2", port = 0))
    }

    @Test
    fun `the service type and version are what both ends expect`() {
        assertEquals("_streampulse._tcp.", RemoteService.TYPE)
        assertEquals("1", RemoteService.VERSION)
        assertEquals("required", RemoteService.PIN_REQUIRED)
    }
}
