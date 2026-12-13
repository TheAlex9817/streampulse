package com.iptvplayer.core.remote

import android.content.Context
import android.net.nsd.NsdManager
import com.iptvplayer.core.common.bestEffort
import android.net.nsd.NsdServiceInfo

/** The mDNS service both ends agree on. */
object RemoteService {
    /** NSD wants the trailing dot. */
    const val TYPE = "_streampulse._tcp."

    const val KEY_VERSION = "version"
    const val KEY_PIN = "pin"

    /** Stable per install: the identity peers deduplicate by. */
    const val KEY_ID = "id"

    /** The name a person reads. Never the mDNS instance name: NSD renames those. */
    const val KEY_NAME = "name"

    const val VERSION = "1"
    const val PIN_REQUIRED = "required"

    /**
     * The instance name the network sees.
     *
     * It ends with a short install id so this install's registrations never
     * clash with each other: NSD renames on a clash, and a device that renamed
     * itself "SHIELD (3)" is a device nobody recognises — every restart of the
     * advertisement invented a new ghost. The readable name travels in the TXT
     * record instead.
     */
    fun instanceName(deviceName: String, installId: String): String {
        val readable = deviceName.trim()
            .replace(Regex("[^\\p{L}\\p{N} ._-]"), "")
            .replace(Regex("\\s+"), " ")
            .take(MAX_READABLE)
            .ifBlank { "IPTV" }
        val suffix = installId.filter { it.isLetterOrDigit() }.take(8).ifBlank { "0" }
        return "$readable-$suffix"
    }

    /** DNS-SD labels are 63 bytes; leave room for the suffix. */
    private const val MAX_READABLE = 40
}

/** One device on the network, as the controller sees it. */
data class RemoteDevice(
    /** mDNS service name; stable while the target is registered. */
    val id: String,
    val name: String,
    /** `http://host:port`, ready for [RemoteClient]. */
    val baseUrl: String,
)

/**
 * A resolved service as a device, or null when the address is not usable.
 *
 * The host arrives as a string because NSD may hand it already resolved or not;
 * an address that does not parse is a device we cannot talk to, and inventing
 * one would put a dead entry in the list.
 */
internal fun remoteDeviceOf(
    instanceName: String,
    attributes: Map<String, String>,
    hostAddress: String?,
    port: Int,
): RemoteDevice? {
    val host = hostAddress?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (port <= 0) return null
    // A peer from an older build has no id/name in its TXT: the instance name is
    // the only thing there is, and showing something is better than dropping it.
    val id = attributes[RemoteService.KEY_ID]?.trim()?.takeIf { it.isNotEmpty() } ?: instanceName
    val name = attributes[RemoteService.KEY_NAME]?.trim()?.takeIf { it.isNotEmpty() } ?: instanceName
    return RemoteDevice(id = id, name = name, baseUrl = "http://$host:$port")
}

/**
 * The target side: advertises the device while remote control is on.
 *
 * The TXT record says that a PIN is required and which protocol version this is;
 * it never carries the PIN itself.
 */
@Suppress("DEPRECATION") // The Executor overloads are API 34; the app supports 26.
class RemoteAdvertiser(context: Context) {

    private val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private var listener: NsdManager.RegistrationListener? = null

    /** The name the network actually shows (NSD appends a suffix on a clash). */
    var registeredName: String? = null
        private set

    fun start(deviceName: String, port: Int, installId: String): Boolean {
        val manager = nsd ?: return false
        if (port <= 0) return false
        stop()
        val info = NsdServiceInfo().apply {
            serviceName = RemoteService.instanceName(deviceName, installId)
            serviceType = RemoteService.TYPE
            this.port = port
            setAttribute(RemoteService.KEY_VERSION, RemoteService.VERSION)
            setAttribute(RemoteService.KEY_PIN, RemoteService.PIN_REQUIRED)
            setAttribute(RemoteService.KEY_ID, installId)
            setAttribute(RemoteService.KEY_NAME, deviceName)
        }
        val registration = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                registeredName = info.serviceName
            }

            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                registeredName = null
            }

            override fun onServiceUnregistered(info: NsdServiceInfo) {
                registeredName = null
            }

            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
        }
        bestEffort {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, registration)
            listener = registration
        }
        return listener != null
    }

    fun stop() {
        val current = listener ?: return
        listener = null
        registeredName = null
        bestEffort { nsd?.unregisterService(current) }
    }
}

/**
 * The controller side: lists the devices that advertise remote control.
 *
 * Resolution is one call per discovery, and a failure only drops that device;
 * one broken peer cannot empty the list.
 */
@Suppress("DEPRECATION") // resolveService(Executor) and hostAddresses are API 34.
class RemoteBrowser(context: Context) {

    private val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private var discovery: NsdManager.DiscoveryListener? = null
    private val resolving = HashSet<String>()

    fun start(onFound: (RemoteDevice) -> Unit, onLost: (String) -> Unit) {
        val manager = nsd ?: return
        stop()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onServiceFound(info: NsdServiceInfo) {
                if (info.serviceType.trimEnd('.') != RemoteService.TYPE.trimEnd('.')) return
                if (!resolving.add(info.serviceName)) return
                var started = false
                bestEffort {
                    manager.resolveService(
                        info,
                        object : NsdManager.ResolveListener {
                            override fun onServiceResolved(resolved: NsdServiceInfo) {
                                resolving.remove(info.serviceName)
                                val device = remoteDeviceOf(
                                    instanceName = resolved.serviceName,
                                    attributes = resolved.attributes.mapValues { (_, value) ->
                                        String(value, Charsets.UTF_8)
                                    },
                                    hostAddress = resolved.host?.hostAddress,
                                    port = resolved.port,
                                )
                                if (device != null) onFound(device)
                            }

                            override fun onResolveFailed(failed: NsdServiceInfo, errorCode: Int) {
                                resolving.remove(failed.serviceName)
                            }
                        },
                    )
                    started = true
                }
                if (!started) resolving.remove(info.serviceName)
            }

            override fun onServiceLost(info: NsdServiceInfo) {
                resolving.remove(info.serviceName)
                onLost(info.serviceName)
            }
        }
        bestEffort {
            manager.discoverServices(RemoteService.TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            discovery = listener
        }
    }

    fun stop() {
        val current = discovery ?: return
        discovery = null
        resolving.clear()
        bestEffort { nsd?.stopServiceDiscovery(current) }
    }
}
