package com.music.bitchord.connect

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.music.bitchord.data.sync.DeviceIdentity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Finding other Dial devices on the network with `NsdManager` (mDNS / DNS-SD),
 * service type `_dialconnect._tcp`. The advertisement holds no name and no song
 * data: only the protocol version and the 8-character short id, which is a hint
 * to find the full id in [ConnectTrustBook]. Trust comes only from the
 * signature at the handshake.
 */
class ConnectDiscovery(context: Context) {

    /** A device found on the network. [shortId] is the hint, [host] and [port] where to connect. */
    data class Found(val shortId: String, val host: String, val port: Int)

    private val manager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager

    private val _found = MutableStateFlow<Map<String, Found>>(emptyMap())

    /** Devices found, by short id. */
    val found: StateFlow<Map<String, Found>> = _found.asStateFlow()

    private var registration: NsdManager.RegistrationListener? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private val resolving = AtomicBoolean(false)
    private val pending = ArrayDeque<NsdServiceInfo>()

    /** Makes this device findable, on [port]. */
    @Synchronized
    fun register(port: Int) {
        val nsd = manager ?: return
        unregister()
        val info = NsdServiceInfo().apply {
            serviceName = "Dial-${DeviceIdentity.shortId()}"
            serviceType = SERVICE_TYPE
            setPort(port)
            setAttribute("v", ConnectLink.PROTOCOL.toString())
            setAttribute("id", DeviceIdentity.shortId())
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        registration = listener
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    @Synchronized
    fun unregister() {
        registration?.let { runCatching { manager?.unregisterService(it) } }
        registration = null
    }

    /** Starts looking for others. */
    @Synchronized
    fun start() {
        val nsd = manager ?: return
        if (discovery != null) return
        val own = "Dial-${DeviceIdentity.shortId()}"
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceFound(info: NsdServiceInfo) {
                if (info.serviceName == own || !info.serviceName.startsWith("Dial-")) return
                synchronized(pending) { pending.addLast(info) }
                resolveNext(nsd)
            }

            override fun onServiceLost(info: NsdServiceInfo) {
                val id = info.serviceName.removePrefix("Dial-")
                _found.value = _found.value - id
            }
        }
        discovery = listener
        runCatching { nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    @Synchronized
    fun stop() {
        discovery?.let { runCatching { manager?.stopServiceDiscovery(it) } }
        discovery = null
        synchronized(pending) { pending.clear() }
        _found.value = emptyMap()
    }

    /** One resolve at a time: NsdManager refuses a second while one runs. */
    @Suppress("DEPRECATION")
    private fun resolveNext(nsd: NsdManager) {
        if (!resolving.compareAndSet(false, true)) return
        val next = synchronized(pending) { pending.removeFirstOrNull() }
        if (next == null) {
            resolving.set(false)
            return
        }
        runCatching {
            nsd.resolveService(
                next,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        resolving.set(false)
                        resolveNext(nsd)
                    }

                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val id = info.attributes["id"]?.decodeToString().orEmpty()
                            .ifBlank { info.serviceName.removePrefix("Dial-") }
                        val host = info.host?.hostAddress
                        if (host != null && id.length in 4..16 && id != DeviceIdentity.shortId()) {
                            _found.value = _found.value + (id to Found(id, host, info.port))
                        }
                        resolving.set(false)
                        resolveNext(nsd)
                    }
                },
            )
        }.onFailure { resolving.set(false) }
    }

    companion object {
        const val SERVICE_TYPE = "_dialconnect._tcp"
    }
}
