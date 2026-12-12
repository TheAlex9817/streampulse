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
    const val VERSION = "1"
    const val PIN_REQUIRED = "required"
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
    id: String,
    name: String,
    hostAddress: String?,
    port: Int,
): RemoteDevice? {
    val host = hostAddress?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (port <= 0) return null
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

    fun start(name: String, port: Int): Boolean {
        val manager = nsd ?: return false
        if (port <= 0) return false
        stop()
        val info = NsdServiceInfo().apply {
            serviceName = name
            serviceType = RemoteService.TYPE
            this.port = port
            setAttribute(RemoteService.KEY_VERSION, RemoteService.VERSION)
            setAttribute(RemoteService.KEY_PIN, RemoteService.PIN_REQUIRED)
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
                                    id = resolved.serviceName,
                                    name = resolved.serviceName,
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
