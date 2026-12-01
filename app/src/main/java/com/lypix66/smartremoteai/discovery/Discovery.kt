package com.lypix66.smartremoteai.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.util.Log
import com.lypix66.smartremoteai.core.RemoteError
import com.lypix66.smartremoteai.core.toRemoteError
import com.lypix66.smartremoteai.devices.DeviceRepository
import com.lypix66.smartremoteai.protocol.PairingProtocol
import com.lypix66.smartremoteai.security.TlsConnector
import com.lypix66.smartremoteai.transport.AdbTransport
import com.lypix66.smartremoteai.transport.FireTvApi
import com.lypix66.smartremoteai.transport.Protocol
import com.lypix66.smartremoteai.transport.RokuTransport
import com.lypix66.smartremoteai.transport.TclTransport
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import kotlin.coroutines.resume

enum class DiscoverySource(val label: String) { REMOTE_MDNS("Android TV Remote"), CAST_MDNS("Google Cast"), SSDP("DIAL/SSDP"), MANUAL("Manuel") }

sealed interface Compatibility {
    data object Checking : Compatibility
    /** Verified: at least one remote-control protocol really answered. */
    data class Compatible(val options: List<ProtocolOption>) : Compatibility
    data class NotCompatible(val reason: String) : Compatibility
}

/** A protocol that answered on this host. [id] = stable SavedTv id for that protocol. */
data class ProtocolOption(val protocol: Protocol, val id: String, val name: String? = null)

data class DiscoveredTv(
    val host: String,
    val name: String,
    val sources: Set<DiscoverySource>,
    val compatibility: Compatibility = Compatibility.Checking,
    val savedId: String? = null,
)

/** Finds TVs on the LAN (mDNS + SSDP + manual IP) and verifies each one by actually opening the pairing port. */
class DiscoveryRepository(context: Context, private val tls: TlsConnector, private val devices: DeviceRepository) {
    private val appContext = context.applicationContext
    private val nsd = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val resolveLock = Mutex()
    /** MAC addresses announced in SSDP "WAKEUP: MAC=…" headers (Wake-on-LAN). Never overwritten. */
    private val macs = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun macFor(host: String): String? = macs[host]

    private val _found = MutableStateFlow<List<DiscoveredTv>>(emptyList())
    val found: StateFlow<List<DiscoveredTv>> = _found.asStateFlow()
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()
    private var scanJob: Job? = null

    fun scan(durationMs: Long = 12_000) {
        scanJob?.cancel()
        _found.update { list -> list.filter { DiscoverySource.MANUAL in it.sources } }
        scanJob = scope.launch {
            _scanning.value = true
            val lock = wifi.createMulticastLock("smartremote-discovery").apply { setReferenceCounted(false) }
            runCatching { lock.acquire() }
            try {
                withTimeoutOrNull(durationMs) {
                    launch { nsdFlow(REMOTE_TYPE).collect { (name, host) -> onFound(host, name, DiscoverySource.REMOTE_MDNS) } }
                    launch { nsdFlow(CAST_TYPE).collect { (name, host) -> onFound(host, name, DiscoverySource.CAST_MDNS) } }
                    launch { repeat(3) { ssdpSearch(); delay(3_000) } }
                    delay(durationMs)
                }
            } finally {
                runCatching { lock.release() }
                _scanning.value = false
            }
        }
    }

    fun stop() { scanJob?.cancel() }

    /** Adds a TV by IP. Returns false if the address is syntactically invalid. */
    fun addManual(rawHost: String): Boolean {
        val host = rawHost.trim()
        if (!isValidHost(host)) return false
        onFound(host, "TV ($host)", DiscoverySource.MANUAL, forceProbe = true)
        return true
    }

    private fun onFound(host: String, name: String, source: DiscoverySource, forceProbe: Boolean = false) {
        var isNew = false
        _found.update { list ->
            val existing = list.firstOrNull { it.host == host }
            if (existing == null) {
                isNew = true
                list + DiscoveredTv(host, name, setOf(source))
            } else {
                // Prefer the friendliest name: Android TV Remote > Cast > SSDP > manual.
                val betterName = if (source.ordinal < existing.sources.minOf { it.ordinal }) name else existing.name
                list.map { if (it.host == host) it.copy(name = betterName, sources = it.sources + source) else it }
            }
        }
        if (isNew || forceProbe) {
            setCompat(host, Compatibility.Checking)
            scope.launch { probe(host) }
        }
    }

    private suspend fun probe(host: String) {
        val (options, atvError) = probeAll(tls, host, macs[host])
        val isFireTv = _found.value.firstOrNull { it.host == host }?.name?.contains("fire", true) == true
        val compat = if (options.isNotEmpty()) Compatibility.Compatible(options)
        else Compatibility.NotCompatible(noProtocolMessage(atvError, isFireTv))
        var savedId: String? = null
        options.forEach { o ->
            (devices.get(o.id) ?: devices.devices.value.firstOrNull { it.host == host && it.protocol == o.protocol })?.let { saved ->
                if (savedId == null) savedId = saved.id
                if (saved.host != host) devices.update(saved.id) { it.copy(host = host) } // IP changed (DHCP)
            }
        }
        val betterName = options.firstNotNullOfOrNull { it.name }
        _found.update { list -> list.map { if (it.host == host) it.copy(compatibility = compat, savedId = savedId, name = betterName ?: it.name) else it } }
    }

    private fun setCompat(host: String, c: Compatibility) =
        _found.update { list -> list.map { if (it.host == host) it.copy(compatibility = c) else it } }

    @Suppress("DEPRECATION")
    private fun nsdFlow(type: String): Flow<Pair<String, String>> = callbackFlow {
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { Log.w(TAG, "NSD start failed $errorCode"); close() }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                launch {
                    val resolved = resolve(serviceInfo) ?: return@launch
                    val host = resolved.host?.hostAddress ?: return@launch
                    if (host.contains(':')) return@launch // IPv6 link-local: skip, IPv4 is announced too
                    val friendly = resolved.attributes["fn"]?.toString(Charsets.UTF_8) ?: resolved.serviceName
                    trySend(friendly to host)
                }
            }
        }
        nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose { runCatching { nsd.stopServiceDiscovery(listener) } }
    }

    /** NsdManager only resolves one service at a time on older Android versions: serialize. */
    @Suppress("DEPRECATION")
    private suspend fun resolve(info: NsdServiceInfo): NsdServiceInfo? = resolveLock.withLock {
        withTimeoutOrNull(5_000) {
            suspendCancellableCoroutine { cont ->
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { if (cont.isActive) cont.resume(null) }
                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) { if (cont.isActive) cont.resume(serviceInfo) }
                })
            }
        }
    }

    /** SSDP M-SEARCH for DIAL devices (most Android TV / Google TV answer). Only a hint: the TLS probe decides. */
    private suspend fun ssdpSearch() = withContext(Dispatchers.IO) {
        val request = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:dial-multiscreen-org:service:dial:1\r\n\r\n".toByteArray()
        runCatching {
            MulticastSocket(null as java.net.SocketAddress?).use { socket ->
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(0))
                socket.soTimeout = 2_500
                socket.send(DatagramPacket(request, request.size, InetAddress.getByName("239.255.255.250"), 1900))
                val buffer = ByteArray(2048)
                val end = System.currentTimeMillis() + 2_500
                while (System.currentTimeMillis() < end) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try { socket.receive(packet) } catch (_: SocketTimeoutException) { break }
                    val text = String(packet.data, 0, packet.length)
                    val location = text.lineSequence().firstOrNull { it.startsWith("LOCATION:", true) }?.substringAfter(':')?.trim()
                    val host = packet.address.hostAddress ?: continue
                    text.lineSequence().firstOrNull { it.startsWith("WAKEUP:", true) }
                        ?.let { Regex("MAC=([0-9A-Fa-f:]{17})").find(it)?.groupValues?.get(1) }
                        ?.let { macs.putIfAbsent(host, it.lowercase()) }
                    if (_found.value.none { it.host == host }) {
                        val name = location?.let { fetchFriendlyName(it) } ?: "Appareil DIAL ($host)"
                        onFound(host, name, DiscoverySource.SSDP)
                    }
                }
            }
        }.onFailure { Log.w(TAG, "SSDP failed: ${it.message}") }
    }

    /** Minimal HTTP GET (cleartext stays disabled app-wide) to read the UPnP friendlyName. */
    private fun fetchFriendlyName(location: String): String? = runCatching {
        val uri = URI(location)
        Socket().use { s ->
            s.connect(InetSocketAddress(uri.host, if (uri.port > 0) uri.port else 80), 2_000)
            s.soTimeout = 2_000
            s.getOutputStream().write("GET ${uri.rawPath.ifEmpty { "/" }} HTTP/1.0\r\nHost: ${uri.host}\r\n\r\n".toByteArray())
            val body = s.getInputStream().readBytes().toString(Charsets.UTF_8)
            Regex("<friendlyName>(.*?)</friendlyName>").find(body)?.groupValues?.get(1)?.trim()
        }
    }.getOrNull()

    companion object {
        private const val TAG = "Discovery"
        const val REMOTE_TYPE = "_androidtvremote2._tcp."
        const val CAST_TYPE = "_googlecast._tcp."

        fun isValidHost(host: String): Boolean {
            val parts = host.split('.')
            return parts.size == 4 && parts.all { p -> p.toIntOrNull()?.let { it in 0..255 } == true && p.length in 1..3 }
        }

        /** Tries every supported protocol in parallel. Returns the ones that answered + the Android TV error. */
        suspend fun probeAll(tls: TlsConnector, host: String, mac: String? = null): Pair<List<ProtocolOption>, Throwable?> = coroutineScope {
            val atv = async { runCatching { probeCompatibility(tls, host) } }
            val fire = async { FireTvApi.isFireTv(host) }
            val roku = async { runCatching { RokuTransport.deviceInfo(host) }.getOrNull() }
            val adb = async { AdbTransport.probe(host) }
            val tcl = async { runCatching { java.net.Socket().use { it.connect(java.net.InetSocketAddress(host, TclTransport.PORT), 2_000) }; true }.getOrDefault(false) }
            awaitAll(atv, roku, adb, tcl)
            val options = buildList {
                if (fire.await()) add(ProtocolOption(Protocol.FIRE_TV, Protocol.FIRE_TV.idPrefix + (mac ?: host)))
                atv.await().getOrNull()?.let { add(ProtocolOption(Protocol.ANDROID_TV, it)) }
                roku.await()?.let { add(ProtocolOption(Protocol.ROKU, Protocol.ROKU.idPrefix + (it.serial ?: host), it.name)) }
                if (adb.await()) add(ProtocolOption(Protocol.ADB, Protocol.ADB.idPrefix + host))
                if (tcl.await()) add(ProtocolOption(Protocol.TCL_NSCREEN, Protocol.TCL_NSCREEN.idPrefix + host))
            }
            options to atv.await().exceptionOrNull()
        }

        fun noProtocolMessage(atvError: Throwable?, fireTv: Boolean): String {
            val base = if (atvError != null && atvError.toRemoteError() is RemoteError.Timeout) RemoteError.Timeout().message!!
            else "Aucun service de télécommande ouvert (Android TV Remote, Roku, ADB, TCL)."
            return base + if (fireTv) " Fire TV : active Paramètres → Ma Fire TV → Options pour les développeurs → Débogage ADB, puis relance la recherche. Ou utilise le mode Bluetooth."
            else " Utilise le mode Bluetooth, ou active le débogage ADB réseau dans les options développeur de la TV puis relance la recherche."
        }

        /** Opens a TLS session on port 6467. Returns the TV certificate fingerprint. Throws on failure. */
        suspend fun probeCompatibility(tls: TlsConnector, host: String): String = withContext(Dispatchers.IO) {
            if (!isValidHost(host)) throw RemoteError.BadAddress()
            tls.open(host, PairingProtocol.PORT, readTimeoutMs = 3_000, connectTimeoutMs = 3_000).use { s ->
                TlsConnector.fingerprint(TlsConnector.peerCertificate(s))
            }
        }
    }
}
