package com.iptvplayer.core.cast

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Sends AVTransport SOAP commands to a DLNA renderer.
 *
 * The renderer plays the stream itself; we only tell it what to play and
 * when. Seek uses the renderer's notion of time (HH:MM:SS or HH:MM:SS.mmm).
 */
class DlnaController(private val client: OkHttpClient) {

    suspend fun setUri(device: DlnaDevice, url: String, title: String = "IPTV"): Boolean =
        send(device, "SetAVTransportURI", """
            <u:SetAVTransportURI xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
              <InstanceID>0</InstanceID>
              <CurrentURI>${escape(url)}</CurrentURI>
              <CurrentURIMetaData>${escape(didl(title, url))}</CurrentURIMetaData>
            </u:SetAVTransportURI>
        """.trimIndent())

    suspend fun play(device: DlnaDevice): Boolean =
        send(device, "Play", """
            <u:Play xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
              <InstanceID>0</InstanceID>
              <Speed>1</Speed>
            </u:Play>
        """.trimIndent())

    suspend fun pause(device: DlnaDevice): Boolean =
        send(device, "Pause", """
            <u:Pause xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
              <InstanceID>0</InstanceID>
            </u:Pause>
        """.trimIndent())

    suspend fun stop(device: DlnaDevice): Boolean =
        send(device, "Stop", """
            <u:Stop xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
              <InstanceID>0</InstanceID>
            </u:Stop>
        """.trimIndent())

    suspend fun seek(device: DlnaDevice, target: String): Boolean =
        send(device, "Seek", """
            <u:Seek xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
              <InstanceID>0</InstanceID>
              <Unit>REL_TIME</Unit>
              <Target>$target</Target>
            </u:Seek>
        """.trimIndent())

    private suspend fun send(device: DlnaDevice, action: String, body: String): Boolean {
        // SOAP is a network round trip: never on the caller's (main) thread,
        // where a slow renderer would freeze the player UI.
        return withContext(Dispatchers.IO) {
            val envelope = """<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
  <s:Body>$body</s:Body>
</s:Envelope>"""
            val request = Request.Builder()
                .url(device.controlUrl)
                .addHeader("Content-Type", "text/xml; charset=\"utf-8\"")
                .addHeader("SOAPAction", "\"urn:schemas-upnp-org:service:AVTransport:1#$action\"")
                .post(envelope.toRequestBody("text/xml; charset=utf-8".toMediaType()))
                .build()
            try {
                client.newCall(request).execute().use { it.isSuccessful }
            } catch (_: IOException) {
                false
            }
        }
    }

    private fun escape(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun didl(title: String, url: String): String =
        "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
            "<item id=\"0\" parentID=\"-1\" restricted=\"1\">" +
            "<dc:title>${escape(title)}</dc:title>" +
            "<upnp:class>object.item.videoItem</upnp:class>" +
            "<res protocolInfo=\"http-get:*:video/*:*\">${escape(url)}</res>" +
            "</item></DIDL-Lite>"
}
