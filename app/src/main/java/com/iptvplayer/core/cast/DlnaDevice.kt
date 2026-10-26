package com.iptvplayer.core.cast

/**
 * A DLNA/UPnP MediaRenderer discovered on the local network.
 *
 * The control URL is where SOAP commands (SetAVTransportURI, Play, ...) go;
 * the location is the device description document we parsed it from.
 */
data class DlnaDevice(
    val udn: String,
    val friendlyName: String,
    val controlUrl: String,
    val location: String,
)
