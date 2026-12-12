package com.iptvplayer.core.cast

import com.iptvplayer.core.common.bestEffort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Discovers DLNA MediaRenderers on the local network via SSDP.
 *
 * SSDP is a multicast UDP protocol: we send an M-SEARCH to 239.255.255.250:1900
 * and collect the responses, each of which points at a device description
 * document we then parse to find the AVTransport control URL.
 */
class DlnaDiscovery {

    private val found = ConcurrentHashMap<String, DlnaDevice>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    suspend fun discover(timeoutMs: Int = 4000): List<DlnaDevice> = withContext(Dispatchers.IO) {
        found.clear()
        inFlight.clear()
        // One description fetch per device in parallel: fetched in series, a
        // few slow devices stretched a 4 s search into 20 s.
        val pool = java.util.concurrent.Executors.newFixedThreadPool(PARALLEL_FETCHES)
        val socket = DatagramSocket()
        try {
            socket.soTimeout = 200
            val multicast = InetAddress.getByName("239.255.255.250")
            val search = ("M-SEARCH * HTTP/1.1\r\n" +
                "HOST: 239.255.255.250:1900\r\n" +
                "MAN: \"ssdp:discover\"\r\n" +
                "MX: 2\r\n" +
                "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n" +
                "\r\n").toByteArray()

            val deadline = System.currentTimeMillis() + timeoutMs
            val packet = DatagramPacket(search, search.size, multicast, 1900)
            socket.send(packet)

            val buf = ByteArray(4096)
            while (System.currentTimeMillis() < deadline) {
                try {
                    val resp = DatagramPacket(buf, buf.size)
                    socket.receive(resp)
                    val text = String(resp.data, 0, resp.length, Charsets.UTF_8)
                    parseLocation(text)?.let { loc ->
                        if (!found.containsKey(loc) && inFlight.add(loc)) {
                            pool.execute {
                                parseDevice(loc, PER_DEVICE_TIMEOUT_MS)?.let { dev -> found[loc] = dev }
                            }
                        }
                    }
                } catch (_: Exception) {
                    // timeout on receive, keep going until deadline
                }
            }
        } finally {
            socket.close()
        }
        // The descriptions started inside the window may still be in flight.
        pool.shutdown()
        bestEffort { pool.awaitTermination(IN_FLIGHT_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS) }
        pool.shutdownNow()
        found.values.toList()
    }

    private fun parseLocation(response: String): String? {
        for (line in response.lines()) {
            val idx = line.indexOf(':')
            if (idx > 0 && line.substring(0, idx).trim().equals("LOCATION", ignoreCase = true)) {
                return line.substring(idx + 1).trim()
            }
        }
        return null
    }

    /** Parses one SSDP location into a renderer, resolving a relative control URL. */
    internal fun parseDevice(location: String, timeoutMs: Int = PER_DEVICE_TIMEOUT_MS): DlnaDevice? {
        return try {
            val url = URL(location)
            val conn = url.openConnection()
            val timeout = timeoutMs.coerceIn(1, 3000)
            conn.connectTimeout = timeout
            conn.readTimeout = timeout
            val stream = conn.getInputStream()
            val factory = XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            parser.setInput(stream, "UTF-8")

            var udn = ""
            var friendlyName = "DLNA device"
            var controlUrl = ""
            var inService = false
            var serviceType = ""
            var currentTag = ""

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        currentTag = parser.name
                        if (currentTag == "service") inService = true
                    }
                    XmlPullParser.TEXT -> {
                        val text = parser.text.trim()
                        when (currentTag) {
                            "UDN" -> if (udn.isEmpty()) udn = text
                            "friendlyName" -> if (friendlyName == "DLNA device") friendlyName = text
                            "serviceType" -> if (inService) serviceType = text
                            "controlURL" -> if (inService && serviceType.contains("AVTransport")) controlUrl = text
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name == "service") inService = false
                        currentTag = ""
                    }
                }
                event = parser.next()
            }
            stream.close()

            if (controlUrl.isEmpty()) return null
            // Resolve relative control URL against the device location.
            val resolved = if (controlUrl.startsWith("http")) controlUrl
            else URL(url, controlUrl).toString()
            DlnaDevice(udn = udn, friendlyName = friendlyName, controlUrl = resolved, location = location)
        } catch (_: Exception) {
            null
        }
    }
}

private const val PARALLEL_FETCHES = 4

/** A description document is small; a device that needs more than this is out. */
private const val PER_DEVICE_TIMEOUT_MS = 2_500

/** How long the discovery waits for descriptions still in flight. */
private const val IN_FLIGHT_WAIT_MS = 2_500L
