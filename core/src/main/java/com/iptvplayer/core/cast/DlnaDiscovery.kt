package com.iptvplayer.core.cast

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

    suspend fun discover(timeoutMs: Int = 4000): List<DlnaDevice> = withContext(Dispatchers.IO) {
        found.clear()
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
                        if (!found.containsKey(loc)) {
                            // Fetching the description is a network round trip:
                            // give it only what is left of the discovery window,
                            // or a few slow devices stretch a 4 s search to 20 s.
                            val remaining = (deadline - System.currentTimeMillis()).toInt().coerceAtLeast(1)
                            parseDevice(loc, remaining)?.let { dev -> found[loc] = dev }
                        }
                    }
                } catch (_: Exception) {
                    // timeout on receive, keep going until deadline
                }
            }
        } finally {
            socket.close()
        }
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

    private fun parseDevice(location: String, timeoutMs: Int): DlnaDevice? {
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
