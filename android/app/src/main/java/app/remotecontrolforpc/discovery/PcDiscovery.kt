package app.remotecontrolforpc.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.Inet4Address
import java.util.ArrayDeque

/**
 * Browses for "_pcremote._tcp" with Android's NsdManager while the connect screen is visible.
 * Android resolves one service at a time, so found services wait in a queue.
 */
@Suppress("DEPRECATION")   // resolveService is deprecated on Android 14 but still works on every version we support
class PcDiscovery(context: Context) {
    private val nsd = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val lock = Any()
    private val _found = MutableStateFlow<List<DiscoveredPc>>(emptyList())
    private val byInstance = LinkedHashMap<String, DiscoveredPc>()
    private val pending = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var listener: NsdManager.DiscoveryListener? = null

    val found: StateFlow<List<DiscoveredPc>> = _found

    fun start() {
        val manager = nsd ?: return
        synchronized(lock) { if (listener != null) return }
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { synchronized(lock) { listener = null } }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onServiceFound(info: NsdServiceInfo) {
                synchronized(lock) { pending.add(info) }
                resolveNext()
            }

            override fun onServiceLost(info: NsdServiceInfo) {
                synchronized(lock) {
                    byInstance.remove(info.serviceName)
                    _found.value = byInstance.values.toList()
                }
            }
        }
        synchronized(lock) { listener = l }
        try {
            manager.discoverServices(Discovery.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l)
        } catch (e: IllegalArgumentException) {
            synchronized(lock) { listener = null }
        }
    }

    fun stop() {
        val l: NsdManager.DiscoveryListener
        synchronized(lock) {
            l = listener ?: return
            listener = null
            pending.clear()
            resolving = false
            byInstance.clear()
            _found.value = emptyList()
        }
        try { nsd?.stopServiceDiscovery(l) } catch (e: IllegalArgumentException) { /* already stopped */ }
    }

    private fun resolveNext() {
        val manager = nsd ?: return
        val next: NsdServiceInfo
        synchronized(lock) {
            if (resolving) return
            next = pending.poll() ?: return
            resolving = true
        }
        try {
            manager.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = done()

                override fun onServiceResolved(info: NsdServiceInfo) {
                    val host = info.host
                    // Only IPv4: an IPv6 link-local address would need an interface scope that the TLS client does not carry.
                    if (host is Inet4Address) {
                        Discovery.fromTxt(info.serviceName, host.hostAddress ?: "", info.port, info.attributes)?.let { pc ->
                            synchronized(lock) {
                                if (listener != null) {
                                    byInstance[info.serviceName] = pc
                                    _found.value = byInstance.values.toList()
                                }
                            }
                        }
                    }
                    done()
                }

                private fun done() {
                    synchronized(lock) { resolving = false }
                    resolveNext()
                }
            })
        } catch (e: IllegalArgumentException) {
            synchronized(lock) { resolving = false }
        }
    }
}
