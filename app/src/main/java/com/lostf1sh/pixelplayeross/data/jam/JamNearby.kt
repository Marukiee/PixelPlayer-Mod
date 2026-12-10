package com.lostf1sh.pixelplayeross.data.jam

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Mod: finding each other on the Wi-Fi (mDNS, `_spotcopy-jam._tcp`), as SpotCopy does. While the app is open or hosts,
 * it offers itself with its name and, while it hosts, its Jam; Connect looks for the others. TXT never holds a server
 * name or user (agreement 3): only the name shown in Jams, the device and the app. Guest networks that keep devices
 * apart show nobody, and then Connect simply has no Jams nearby.
 */
@Singleton
class JamNearby @Inject constructor(@ApplicationContext context: Context) {
    private val nsd: NsdManager? = context.getSystemService(NsdManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var registration: NsdManager.RegistrationListener? = null
    private var ourName: String? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private val pending = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private val found = LinkedHashMap<String, JamDevice>()

    private val _devices = MutableStateFlow<List<JamDevice>>(emptyList())

    /** Apps open on this Wi-Fi: Jams to join (with [JamDevice.jam]) and devices to invite (without). */
    val devices: StateFlow<List<JamDevice>> = _devices.asStateFlow()

    /** Debug only: devices added by hand (`--es jamhost`, `--es jamdevice`), as NSD does not cross the emulator's NAT. */
    private val manual = LinkedHashMap<String, JamDevice>()

    /** Offers this app (again, with what changed: a Jam started or ended). Main thread. */
    fun offer(port: Int, who: String, device: String, jam: String?) {
        val nsd = nsd ?: return
        if (port <= 0) return
        withdraw()
        val info = NsdServiceInfo().apply {
            serviceName = "PixelPlayer $who".take(60)
            serviceType = JamWire.SERVICE_TYPE
            setPort(port)
            setAttribute("v", JamWire.VERSION.toString())
            setAttribute("name", device.take(JamWire.MAX_NAME))
            setAttribute("who", who.take(JamWire.MAX_WHO))
            setAttribute("app", JamWire.APP)
            if (jam != null) setAttribute("jam", jam)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) { main.post { ourName = i.serviceName } }
            override fun onRegistrationFailed(i: NsdServiceInfo, code: Int) { Timber.tag(TAG).w("Offer failed: %d", code) }
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, code: Int) {}
        }
        registration = listener
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
            .onFailure { Timber.tag(TAG).w(it, "Could not offer the Jam service") }
    }

    fun withdraw() {
        registration?.let { r -> runCatching { nsd?.unregisterService(r) } }
        registration = null
    }

    /** Looks for Jams and apps nearby while Connect or the Jam sheet is open. Main thread. */
    fun look(on: Boolean) {
        val nsd = nsd ?: return
        if (on && discovery == null) {
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(type: String) {}
                override fun onDiscoveryStopped(type: String) {}
                override fun onStartDiscoveryFailed(type: String, code: Int) { main.post { discovery = null } }
                override fun onStopDiscoveryFailed(type: String, code: Int) {}
                override fun onServiceFound(i: NsdServiceInfo) {
                    main.post { if (i.serviceName != ourName) { pending += i; next() } }
                }
                override fun onServiceLost(i: NsdServiceInfo) {
                    main.post { if (found.remove(i.serviceName) != null) publish() }
                }
            }
            discovery = listener
            runCatching { nsd.discoverServices(JamWire.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
                .onFailure { discovery = null }
        } else if (!on && discovery != null) {
            discovery?.let { d -> runCatching { nsd.stopServiceDiscovery(d) } }
            discovery = null
            pending.clear()
        }
    }

    /** One resolve at a time, as older Android versions allow. */
    @Suppress("DEPRECATION")
    private fun next() {
        val nsd = nsd ?: return
        if (resolving) return
        val info = pending.removeFirstOrNull() ?: return
        resolving = true
        runCatching {
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(i: NsdServiceInfo, code: Int) { main.post { resolving = false; next() } }
                override fun onServiceResolved(i: NsdServiceInfo) {
                    main.post {
                        resolving = false
                        val attributes = i.attributes
                        fun text(key: String) = attributes[key]?.toString(Charsets.UTF_8).orEmpty()
                        val host = i.host?.hostAddress
                        if (host != null && text("v") == JamWire.VERSION.toString() && i.serviceName != ourName) {
                            // A link-local IPv6 address needs brackets to be dialled, and no zone.
                            val address = if (host.contains(':')) "[${host.substringBefore('%')}]:${i.port}" else "$host:${i.port}"
                            found[i.serviceName] = JamDevice(
                                key = i.serviceName,
                                who = JamWire.clean(text("who").ifBlank { text("name") }, JamWire.MAX_WHO),
                                device = JamWire.clean(text("name"), JamWire.MAX_NAME),
                                app = JamWire.clean(text("app"), JamWire.MAX_APP),
                                jam = text("jam").takeIf { it.isNotBlank() },
                                address = address
                            )
                            publish()
                        }
                        next()
                    }
                }
            })
        }.onFailure { resolving = false }
    }

    /** Debug only: a Jam or device at [address] that NSD cannot find on the emulator. */
    fun addManual(device: JamDevice) {
        manual[device.key] = device
        publish()
    }

    private fun publish() {
        _devices.value = found.values.toList() + manual.values
    }

    private companion object {
        const val TAG = "JamNearby"
    }
}
