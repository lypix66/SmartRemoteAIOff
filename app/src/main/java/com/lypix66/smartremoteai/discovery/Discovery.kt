package com.lypix66.smartremoteai.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import com.lypix66.smartremoteai.core.RemoteError
import com.lypix66.smartremoteai.core.toRemoteError
import com.lypix66.smartremoteai.devices.DeviceRepository
import com.lypix66.smartremoteai.devices.SavedTv
import com.lypix66.smartremoteai.net.LanNetwork
import com.lypix66.smartremoteai.net.LanSweeper
import com.lypix66.smartremoteai.protocol.PairingProtocol
import com.lypix66.smartremoteai.security.TlsConnector
import com.lypix66.smartremoteai.transport.AdbTransport
import com.lypix66.smartremoteai.transport.FireTvApi
import com.lypix66.smartremoteai.transport.LanHttp
import com.lypix66.smartremoteai.transport.Protocol
import com.lypix66.smartremoteai.transport.RokuTransport
import com.lypix66.smartremoteai.transport.TclTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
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
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.SocketTimeoutException
import java.net.URI
import kotlin.coroutines.resume

/** Ordered from the friendliest device name to the least friendly one. */
enum class DiscoverySource(val label: String) {
    REMOTE_MDNS("Android TV Remote"), FIRE_MDNS("Fire TV"), CAST_MDNS("Google Cast"), SSDP("DIAL/SSDP"), SWEEP("Balayage du réseau"), MANUAL("Manuel")
}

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

/** Finds TVs on the LAN (mDNS + SSDP + address sweep + manual IP) and verifies each one by actually opening its control port. */
class DiscoveryRepository(context: Context, private val tls: TlsConnector, private val devices: DeviceRepository, private val lan: LanNetwork) {
    private val appContext = context.applicationContext
    private val nsd = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val resolveLock = Mutex()
    /** MAC addresses announced in SSDP "WAKEUP: MAC=…" headers (Wake-on-LAN). Never overwritten. */
    private val macs = java.util.concurrent.ConcurrentHashMap<String, String>()

    private val probes = java.util.concurrent.ConcurrentHashMap<String, Job>()

    fun macFor(host: String): String? = macs[host]

    private val _found = MutableStateFlow<List<DiscoveredTv>>(emptyList())
    val found: StateFlow<List<DiscoveredTv>> = _found.asStateFlow()
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()
    private var scanJob: Job? = null
    @Volatile private var scanId = 0

    @Synchronized
    fun scan(durationMs: Long = 15_000) {
        scanJob?.cancel()
        val id = ++scanId
        // Addresses that already worked are asked again directly, without waiting for the TV to announce itself.
        val known = (_found.value.filter { it.compatibility is Compatibility.Compatible }.map { it.host } +
            devices.devices.value.filter { it.protocol != Protocol.BLUETOOTH }.map { it.host }).distinct()
        _found.update { list -> list.filter { DiscoverySource.MANUAL in it.sources } }
        _scanning.value = true
        scanJob = scope.launch {
            lan.refresh()
            lan.awaitUp(WIFI_WAIT_MS)
            val lock = wifi.createMulticastLock("smartremote-discovery").apply { setReferenceCounted(false) }
            runCatching { lock.acquire() }
            try {
                withTimeoutOrNull(durationMs) {
                    // Manual entries stay listed, so their last verdict (maybe "TV off") must be checked again.
                    _found.value.forEach { startProbe(it.host) }
                    launch { browse(REMOTE_TYPE, DiscoverySource.REMOTE_MDNS) }
                    launch { browse(FIRE_TYPE, DiscoverySource.FIRE_MDNS) }
                    launch { browse(CAST_TYPE, DiscoverySource.CAST_MDNS) }
                    launch { repeat(3) { ssdpSearch(); delay(2_000) } }
                    known.forEach { host -> launch { probeQuietly(host) } }
                    launch { sweepNetwork() }
                    delay(durationMs)
                }
            } finally {
                runCatching { lock.release() }
            }
        }.apply {
            // A cancelled scan ends late (blocking sockets): it must not mark the next one as finished.
            invokeOnCompletion { if (scanId == id) _scanning.value = false }
        }
    }

    private suspend fun browse(type: String, source: DiscoverySource) {
        // NSD start failures are transient (previous search still stopping, too many requests): try again.
        repeat(4) {
            try { nsdFlow(type).collect { (name, host) -> onFound(host, name, source) } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { Log.w(TAG, "NSD $type: ${e.message}") }
            delay(1_500)
        }
    }

    /** Fallback that does not depend on multicast. Two passes: a TV in Wi-Fi power saving can miss the first one. */
    private suspend fun sweepNetwork() {
        repeat(2) { pass ->
            val done = _found.value.filter { it.compatibility is Compatibility.Compatible }.map { it.host }.toSet()
            val hosts = lan.subnets().flatMap { LanSweeper.hosts(it.address, it.prefix) }.distinct() - done
            coroutineScope {
                val probing = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
                val onOpen = { host: String, _: Int -> if (probing.add(host)) launch { probeQuietly(host) } }
                val alive = LanSweeper.sweep(hosts, if (pass == 0) MAIN_PORTS else MAIN_PORTS + OTHER_PORTS) { h, p -> onOpen(h, p) }
                // First pass: the less common ports are only tried on addresses where something lives.
                if (pass == 0) LanSweeper.sweep(alive.toList(), OTHER_PORTS) { h, p -> onOpen(h, p) }
            }
            delay(1_500)
        }
    }

    /** Verifies a host nobody announced. Listed only if it is a TV: other devices of the house are not reported. */
    private suspend fun probeQuietly(host: String) {
        val listed = _found.value.firstOrNull { it.host == host }
        if (listed != null && listed.compatibility !is Compatibility.NotCompatible) return
        val (options, _) = probeWithRetry(host)
        if (options.isEmpty()) return
        val name = if (options.any { it.protocol == Protocol.FIRE_TV }) "Fire TV ($host)" else "TV ($host)"
        _found.update { list -> if (list.any { it.host == host }) list else list + DiscoveredTv(host, name, setOf(DiscoverySource.SWEEP)) }
        publishProbe(host, options, null)
    }

    fun stop() { scanJob?.cancel() }

    /** Checks one listed device again (it may have been asleep). */
    fun retry(host: String) = startProbe(host, wake = true)

    /** Adds a TV by IP. Returns false if the address is syntactically invalid. */
    fun addManual(rawHost: String): Boolean {
        val host = rawHost.trim()
        if (!isValidHost(host)) return false
        onFound(host, "TV ($host)", DiscoverySource.MANUAL)
        startProbe(host, wake = true)
        return true
    }

    /** Takes a manually added address off the list. */
    fun remove(host: String) {
        probes.remove(host)?.cancel()
        _found.update { list -> list.filterNot { it.host == host } }
    }

    private fun onFound(host: String, name: String, source: DiscoverySource) {
        var verify = false
        _found.update { list ->
            val existing = list.firstOrNull { it.host == host }
            if (existing == null) {
                verify = true
                list + DiscoveredTv(host, name, setOf(source))
            } else {
                // A device that announces itself is awake: a previous "not compatible" verdict is worth checking again.
                verify = source !in existing.sources && existing.compatibility is Compatibility.NotCompatible
                // Prefer the friendliest name: see DiscoverySource order.
                val betterName = if (source.ordinal < existing.sources.minOf { it.ordinal }) name else existing.name
                list.map { if (it.host == host) it.copy(name = betterName, sources = it.sources + source) else it }
            }
        }
        if (verify) startProbe(host)
    }

    /** [wake] = the user pointed at this very device: wake it like a connection would. Never done for a mere search. */
    private fun startProbe(host: String, wake: Boolean = false) {
        _found.update { list -> list.map { if (it.host == host) it.copy(compatibility = Compatibility.Checking) else it } }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val (options, atvError) = probeWithRetry(host, wake)
            ensureActive() // a newer check of the same host has taken over
            publishProbe(host, options, atvError)
        }
        probes.put(host, job)?.cancel()
        job.start()
    }

    /** One missed answer proves nothing (TV waking up, lost packet): only give up after several tries. */
    private suspend fun probeWithRetry(host: String, wake: Boolean = false): Pair<List<ProtocolOption>, Throwable?> {
        var result = probeAll(tls, host, macs[host])
        if (wake && result.first.isEmpty()) FireTvApi.wake(host, macs[host], deadlineMs = 8_000)
        for (pause in PROBE_RETRY_MS) {
            if (!shouldRetry(result.first, result.second)) break
            delay(pause)
            result = probeAll(tls, host, macs[host])
        }
        return result
    }

    private suspend fun publishProbe(host: String, options: List<ProtocolOption>, atvError: Throwable?) {
        val isFireTv = _found.value.firstOrNull { it.host == host }?.let { DiscoverySource.FIRE_MDNS in it.sources || it.name.contains("fire", true) } == true
        val compat = if (options.isNotEmpty()) Compatibility.Compatible(options)
        else Compatibility.NotCompatible(noProtocolMessage(atvError, isFireTv))
        var savedId: String? = null
        options.forEach { o ->
            savedFor(o, host)?.let { saved ->
                if (savedId == null) savedId = saved.id
                val mac = saved.mac ?: macs[host].takeIf { saved.protocol == Protocol.FIRE_TV }
                if (saved.host != host || saved.mac != mac) devices.update(saved.id) { it.copy(host = host, mac = mac) } // IP changed (DHCP)
            }
        }
        // A sweep only knows the address: show the name the user knows, if any.
        val savedName = savedId?.let { devices.get(it)?.name }?.takeIf { _found.value.any { t -> t.host == host && t.sources == setOf(DiscoverySource.SWEEP) } }
        val betterName = options.firstNotNullOfOrNull { it.name } ?: savedName
        _found.update { list -> list.map { if (it.host == host) it.copy(compatibility = compat, savedId = savedId, name = betterName ?: it.name) else it } }
    }

    /** The saved TV behind [option], recognised by identity first, by address only when the protocol has no identity. */
    private suspend fun savedFor(option: ProtocolOption, host: String): SavedTv? {
        devices.get(option.id)?.let { return it }
        // The certificate is the identity of an Android TV: same address + other certificate = another TV.
        if (option.protocol == Protocol.ANDROID_TV) return null
        val candidates = devices.devices.value.filter { it.protocol == option.protocol }
        candidates.firstOrNull { it.host == host }?.let { return it }
        if (option.protocol != Protocol.FIRE_TV) return null
        macs[host]?.let { mac -> candidates.firstOrNull { it.mac == mac }?.let { return it } }
        return withContext(Dispatchers.IO) { candidates.firstOrNull { tv -> tv.token != null && FireTvApi.acceptsToken(host, tv.token) } }
    }

    /**
     * Searches the network for a saved TV that no longer answers at its address (the router gave it another one).
     * Returns the new address only if the TV proves it is the same one: certificate, serial number or pairing token.
     */
    suspend fun locate(tv: SavedTv): String? {
        val port = when (tv.protocol) {
            Protocol.ANDROID_TV -> PairingProtocol.PORT
            Protocol.ROKU -> RokuTransport.PORT
            Protocol.FIRE_TV -> FireTvApi.DIAL_PORT
            else -> return null // no identity to recognise the TV by
        }
        val hosts = lan.subnets().flatMap { LanSweeper.hosts(it.address, it.prefix) }.distinct() - tv.host
        val open = java.util.concurrent.ConcurrentLinkedQueue<String>()
        LanSweeper.sweep(hosts, listOf(port)) { h, _ -> open.add(h) }
        for (host in open) {
            val same = when (tv.protocol) {
                Protocol.ANDROID_TV -> runCatching { probeCompatibility(tls, host) }.getOrNull() == tv.id
                Protocol.ROKU -> runCatching { RokuTransport.deviceInfo(host).serial }.getOrNull()?.let { Protocol.ROKU.idPrefix + it } == tv.id
                else -> tv.token != null && FireTvApi.isFireTv(host) && FireTvApi.wake(host, null, deadlineMs = 5_000) &&
                    withContext(Dispatchers.IO) { FireTvApi.acceptsToken(host, tv.token) }
            }
            if (same) return host
        }
        return null
    }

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
                    // Resolution fails or yields IPv6 only now and then: ask again instead of losing the TV.
                    repeat(3) {
                        val resolved = resolve(serviceInfo)
                        val host = resolved?.let { ipv4Of(it) }
                        if (host != null) {
                            val friendly = (resolved.attributes["fn"] ?: resolved.attributes["n"])?.toString(Charsets.UTF_8)?.takeIf { it.isNotBlank() }
                            trySend((friendly ?: resolved.serviceName) to host)
                            return@launch
                        }
                        delay(500)
                    }
                }
            }
        }
        nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose { runCatching { nsd.stopServiceDiscovery(listener) } }
    }

    /** The IPv4 address may not be the first one: since Android 14 a service comes with all its addresses. */
    @Suppress("DEPRECATION")
    private fun ipv4Of(info: NsdServiceInfo): String? {
        val all = if (Build.VERSION.SDK_INT >= 34) info.hostAddresses else listOfNotNull(info.host)
        return all.firstOrNull { it is Inet4Address }?.hostAddress
    }

    /** NsdManager only resolves one service at a time on older Android versions: serialize. */
    private suspend fun resolve(info: NsdServiceInfo): NsdServiceInfo? =
        if (Build.VERSION.SDK_INT >= 34) resolveNow(info) else resolveLock.withLock { resolveNow(info) }

    @Suppress("DEPRECATION")
    private suspend fun resolveNow(info: NsdServiceInfo): NsdServiceInfo? = withTimeoutOrNull(3_000) {
        suspendCancellableCoroutine { cont ->
            val listener = object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { if (cont.isActive) cont.resume(null) }
                override fun onServiceResolved(serviceInfo: NsdServiceInfo) { if (cont.isActive) cont.resume(serviceInfo) }
            }
            if (Build.VERSION.SDK_INT >= 34) cont.invokeOnCancellation { runCatching { nsd.stopServiceResolution(listener) } }
            nsd.resolveService(info, listener)
        }
    }

    /** SSDP M-SEARCH for DIAL devices (most Android TV / Google TV answer). Only a hint: the TLS probe decides. */
    private suspend fun ssdpSearch() = withContext(Dispatchers.IO) {
        val names = this
        val request = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:dial-multiscreen-org:service:dial:1\r\n\r\n".toByteArray()
        runCatching {
            MulticastSocket(null as java.net.SocketAddress?).use { socket ->
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(0))
                socket.soTimeout = 2_500
                val group = InetAddress.getByName("239.255.255.250")
                repeat(2) { socket.send(DatagramPacket(request, request.size, group, 1900)) } // UDP over Wi-Fi gets lost
                val buffer = ByteArray(2048)
                val end = System.currentTimeMillis() + 2_500
                val asked = HashSet<String>()
                while (System.currentTimeMillis() < end) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try { socket.receive(packet) } catch (_: SocketTimeoutException) { break }
                    val text = String(packet.data, 0, packet.length)
                    val location = text.lineSequence().firstOrNull { it.startsWith("LOCATION:", true) }?.substringAfter(':')?.trim()
                    val host = packet.address.hostAddress ?: continue
                    text.lineSequence().firstOrNull { it.startsWith("WAKEUP:", true) }
                        ?.let { Regex("MAC=([0-9A-Fa-f:]{17})").find(it)?.groupValues?.get(1) }
                        ?.let { mac -> if (macs.putIfAbsent(host, mac.lowercase()) == null) rememberMac(host, mac.lowercase()) }
                    if (_found.value.none { it.host == host && DiscoverySource.SSDP in it.sources } && asked.add(host)) {
                        // Aside: a slow device must not eat the listening window of the others.
                        names.launch {
                            val name = location?.let { fetchFriendlyName(it) } ?: _found.value.firstOrNull { it.host == host }?.name
                            onFound(host, name ?: "Appareil DIAL ($host)", DiscoverySource.SSDP)
                        }
                    }
                }
            }
        }.onFailure { Log.w(TAG, "SSDP failed: ${it.message}") }
    }

    /** A Fire TV paired before its MAC address was known: store it, so that Wake-on-LAN works from now on. */
    private fun rememberMac(host: String, mac: String) {
        devices.devices.value.filter { it.protocol == Protocol.FIRE_TV && it.host == host && it.mac == null }
            .forEach { tv -> devices.update(tv.id) { it.copy(mac = mac) } }
    }

    /** Minimal HTTP GET (cleartext stays disabled app-wide) to read the UPnP friendlyName. */
    private fun fetchFriendlyName(location: String): String? = runCatching {
        val uri = URI(location)
        val r = LanHttp.request(uri.host, if (uri.port > 0) uri.port else 80, "GET", uri.rawPath.ifEmpty { "/" }, timeoutMs = 2_000)
        LanHttp.tag(r.body, "friendlyName")?.takeIf { it.isNotBlank() }
    }.getOrNull()

    companion object {
        private const val TAG = "Discovery"
        const val REMOTE_TYPE = "_androidtvremote2._tcp."
        const val CAST_TYPE = "_googlecast._tcp."
        const val FIRE_TYPE = "_amzn-wplay._tcp."
        private const val WIFI_WAIT_MS = 5_000L
        private val PROBE_RETRY_MS = longArrayOf(1_500, 4_000)
        private val MAIN_PORTS = listOf(FireTvApi.DIAL_PORT, PairingProtocol.PORT)
        private val OTHER_PORTS = listOf(FireTvApi.PORT, RokuTransport.PORT, AdbTransport.PORT, TclTransport.PORT)

        /** Nothing answered, or only a fallback protocol while the main one was too slow to answer. */
        internal fun shouldRetry(options: List<ProtocolOption>, atvError: Throwable?): Boolean =
            options.isEmpty() || (options.none { it.protocol.needsPairing } && atvError?.toRemoteError() is RemoteError.Timeout)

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

        /** Says what was really observed: nobody at this address, or a device without any remote-control service. */
        fun noProtocolMessage(atvError: Throwable?, fireTv: Boolean): String = when (atvError?.toRemoteError()) {
            is RemoteError.Timeout, is RemoteError.Unreachable ->
                "Rien ne répond à cette adresse : TV éteinte ou en veille profonde, ou adresse changée par la box. Compare avec l'adresse IP affichée dans les paramètres réseau de la TV."
            else -> "Un appareil répond, mais aucun service de télécommande n'est ouvert (Fire TV, Android TV, Roku, ADB, TCL)." +
                if (fireTv) " Allume la TV avec sa télécommande et attends l'écran d'accueil." else " Vérifie que c'est bien l'adresse de la TV et qu'elle est allumée."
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
