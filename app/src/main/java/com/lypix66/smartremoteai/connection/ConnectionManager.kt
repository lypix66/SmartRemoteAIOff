package com.lypix66.smartremoteai.connection

import android.util.Log
import com.lypix66.smartremoteai.core.RemoteError
import com.lypix66.smartremoteai.core.toRemoteError
import com.lypix66.smartremoteai.data.SettingsRepository
import com.lypix66.smartremoteai.devices.DeviceRepository
import com.lypix66.smartremoteai.devices.SavedTv
import com.lypix66.smartremoteai.protocol.KeyCode
import com.lypix66.smartremoteai.protocol.ProtoMessage
import com.lypix66.smartremoteai.protocol.RemoteProtocol
import com.lypix66.smartremoteai.protocol.readDelimited
import com.lypix66.smartremoteai.protocol.writeDelimited
import com.lypix66.smartremoteai.security.TlsConnector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.lypix66.smartremoteai.transport.Protocol
import com.lypix66.smartremoteai.transport.Transport
import javax.net.ssl.SSLSocket

sealed interface ConnectionState {
    data object Idle : ConnectionState
    data class Connecting(val tv: SavedTv, val attempt: Int, val lastError: RemoteError? = null, val hint: String? = null) : ConnectionState
    /** Only reached after the TV sent remote_start: the session is verified, not assumed. */
    data class Connected(val tv: SavedTv, val tvFeatures: Int, val poweredOn: Boolean) : ConnectionState {
        // Only trust the bitmask if it looks like one (key injection is always present).
        fun supports(feature: Int) = tvFeatures and RemoteProtocol.FEATURE_KEY == 0 || tvFeatures and feature != 0
    }
    data class Failed(val tv: SavedTv, val error: RemoteError) : ConnectionState
}

data class VolumeInfo(val level: Int, val max: Int, val muted: Boolean)

/** Text field currently focused on the TV (from remote_ime_key_inject). */
data class ImeField(val imeCounter: Int, val fieldCounter: Int, val text: String, val label: String?)

/** What the connection needs to know about the local network (faked in tests). */
interface LanLink {
    fun isUp(): Boolean
    suspend fun awaitUp()
    /** New address of [tv] if it moved (DHCP), null if it was not found. */
    suspend fun locate(tv: SavedTv): String?
}

/** [stableMs] = how long a link must hold before past failures are forgotten. */
data class RetryPolicy(val maxAttempts: Int = 12, val baseDelayMs: Long = 1_000, val maxDelayMs: Long = 10_000, val stableMs: Long = 5_000)

/**
 * Owns the command channel (port 6466): handshake, keep-alive, events, commands and auto-reconnection.
 */
class ConnectionManager(
    private val tls: TlsConnector,
    private val devices: DeviceRepository,
    private val settings: SettingsRepository,
    private val appVersion: String,
    private val lan: LanLink,
    private val policy: RetryPolicy = RetryPolicy(),
    private val transportFactory: (SavedTv) -> Transport,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()
    private val _volume = MutableStateFlow<VolumeInfo?>(null)
    val volume: StateFlow<VolumeInfo?> = _volume.asStateFlow()
    private val _ime = MutableStateFlow<ImeField?>(null)
    val ime: StateFlow<ImeField?> = _ime.asStateFlow()

    private var job: Job? = null
    @Volatile private var socket: SSLSocket? = null
    @Volatile private var transport: Transport? = null
    private val writeLock = Mutex()
    private var target: SavedTv? = null
    private var foreground = false
    /** Identifies the current [job]. A cancelled one can linger in a blocking call: it must not touch anything any more. */
    @Volatile private var epoch = 0
    /** Cuts the pause between two attempts short (the Wi-Fi is back). */
    private val retryNow = Channel<Unit>(Channel.CONFLATED)

    val currentTv: SavedTv? get() = target

    @Synchronized
    fun connect(tv: SavedTv) {
        foreground = true
        target = tv
        devices.lastDeviceId = tv.id
        job?.cancel()
        closeSocket()
        val mine = ++epoch
        job = scope.launch { runWithRetry(tv.id, mine) }
    }

    /** Connect to the last used TV if there is one and we are not already connected to it. */
    @Synchronized
    fun resume() {
        foreground = true
        val tv = target ?: devices.lastDeviceId?.let { devices.get(it) } ?: return
        val s = _state.value
        if (job?.isActive == true && (s is ConnectionState.Connected || s is ConnectionState.Connecting)) return
        connect(devices.get(tv.id) ?: return)
    }

    /** App in background: release the socket, keep the target for [resume]. */
    @Synchronized
    fun pause() {
        foreground = false
        epoch++
        job?.cancel(); job = null
        closeSocket()
        _state.value = ConnectionState.Idle
    }

    @Synchronized
    fun disconnect() {
        pause()
        target = null
    }

    fun forget(id: String) {
        if (target?.id == id) disconnect()
    }

    /** The Wi-Fi is (back) up: do not make the user wait for the next attempt, nor press "retry". */
    @Synchronized
    fun onNetworkAvailable() {
        if (!foreground) return
        retryNow.trySend(Unit)
        val s = _state.value
        if (s is ConnectionState.Failed && !s.error.fatal && settings.settings.value.autoReconnect) resume()
    }

    @Synchronized
    private fun publish(mine: Int, state: ConnectionState) { if (mine == epoch) _state.value = state }

    private suspend fun runWithRetry(id: String, mine: Int) {
        var attempt = 0
        var dropped = 0
        var lastError: RemoteError? = null
        while (true) {
            currentCoroutineContext().ensureActive()
            val tv = devices.get(id) ?: run { publish(mine, ConnectionState.Idle); return }
            if (tv.protocol != Protocol.BLUETOOTH && !lan.isUp()) {
                publish(mine, ConnectionState.Connecting(tv, attempt + 1, RemoteError.NoWifi()))
                lan.awaitUp()
            }
            attempt++
            publish(mine, ConnectionState.Connecting(tv, attempt, lastError))
            connectedAt = 0L
            var error: RemoteError = try {
                session(tv, mine)
                RemoteError.Disconnected()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                currentCoroutineContext().ensureActive() // closed on purpose: the error means nothing
                Log.w(TAG, "session failed: ${e.javaClass.simpleName}: ${e.message}")
                if (TlsConnector.isMismatch(e)) RemoteError.CertificateChanged() else e.toRemoteError(commandPort = tv.protocol == Protocol.ANDROID_TV)
            }
            _ime.value = null
            // The link did work: this is a new incident, not one more failure of the previous one.
            if (connectedAt != 0L && System.nanoTime() - connectedAt >= policy.stableMs * 1_000_000) attempt = 0
            // A TV that is starting up hangs up too: only a repeated refusal means that the pairing is gone.
            dropped = if (error is RemoteError.HandshakeDropped) dropped + 1 else 0
            if (dropped >= MAX_DROPPED) error = RemoteError.NotPaired()
            lastError = error

            val autoReconnect = settings.settings.value.autoReconnect
            // Another device may have taken this address, and the TV another one: look for it before giving up.
            if (tv.protocol.hasIdentity && (error is RemoteError.CertificateChanged || (!error.fatal && (attempt % 3 == 2 || !autoReconnect)))) {
                publish(mine, ConnectionState.Connecting(tv, attempt + 1, error, hint = "Recherche de la TV sur le réseau…"))
                val host = try { lan.locate(tv) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                if (host != null && host != tv.host && attempt < policy.maxAttempts) {
                    Log.i(TAG, "TV moved to $host")
                    devices.update(id) { it.copy(host = host) }
                    continue
                }
            }
            if (error.fatal || !autoReconnect || attempt >= policy.maxAttempts) {
                publish(mine, ConnectionState.Failed(devices.get(id) ?: tv, error))
                return
            }
            publish(mine, ConnectionState.Connecting(tv, attempt + 1, error))
            val pause = (policy.baseDelayMs shl (attempt - 1).coerceIn(0, 5)).coerceAtMost(policy.maxDelayMs)
            withTimeoutOrNull(pause) { retryNow.receive() }
        }
    }

    /** nanoTime of the moment the current session was accepted by the TV, 0 = not yet. */
    @Volatile private var connectedAt = 0L

    private suspend fun session(tv: SavedTv, mine: Int) {
        if (tv.protocol == Protocol.ANDROID_TV) atvSession(tv, mine) else transportSession(tv, mine)
    }

    /** Roku / ADB / TCL / Bluetooth: verified handshake, then health monitoring. */
    private suspend fun transportSession(tv: SavedTv, mine: Int) {
        val t = transportFactory(tv)
        try {
            synchronized(this) { if (mine == epoch) transport = t }
            t.open { hint -> (_state.value as? ConnectionState.Connecting)?.let { publish(mine, it.copy(hint = hint)) } }
            devices.update(tv.id) { it.copy(lastConnected = System.currentTimeMillis()) }
            connectedAt = System.nanoTime()
            publish(mine, ConnectionState.Connected(devices.get(tv.id) ?: tv, t.features, t.poweredOn))
            t.monitor()
        } finally {
            // Only release what is ours: a newer session may already have installed its own transport.
            synchronized(this) { if (transport === t) transport = null }
            t.close()
        }
    }

    private suspend fun atvSession(tv: SavedTv, mine: Int) = withContext(Dispatchers.IO) {
        val s = tls.open(tv.host, RemoteProtocol.PORT, readTimeoutMs = READ_TIMEOUT_MS, expectedFingerprint = tv.remoteFingerprint)
        val current = synchronized(this@ConnectionManager) { (mine == epoch).also { if (it) socket = s } }
        if (!current) { runCatching { s.close() }; throw CancellationException("superseded") }
        val remoteFp = TlsConnector.fingerprint(TlsConnector.peerCertificate(s))
        var tvFeatures = 0
        var started = false
        try { while (isActive) {
            val msg = ProtoMessage.parse(readDelimited(s.inputStream))
            when {
                msg.has(RemoteProtocol.FIELD_CONFIGURE) -> {
                    tvFeatures = msg.message(RemoteProtocol.FIELD_CONFIGURE)?.int(1) ?: 0
                    write(RemoteProtocol.configureResponse(RemoteProtocol.WANTED_FEATURES, android.os.Build.MODEL, android.os.Build.MANUFACTURER, PACKAGE, appVersion))
                }
                msg.has(RemoteProtocol.FIELD_SET_ACTIVE) -> write(RemoteProtocol.setActiveResponse(RemoteProtocol.WANTED_FEATURES))
                msg.has(RemoteProtocol.FIELD_PING_REQUEST) -> write(RemoteProtocol.pingResponse(msg.message(RemoteProtocol.FIELD_PING_REQUEST)?.long(1) ?: 0L))
                msg.has(RemoteProtocol.FIELD_START) -> {
                    val on = msg.message(RemoteProtocol.FIELD_START)?.bool(1) ?: false
                    if (!started) {
                        started = true
                        connectedAt = System.nanoTime()
                        // The TV accepted our paired certificate: remember the command-port certificate (pinning).
                        devices.update(tv.id) { it.copy(remoteFingerprint = remoteFp, lastConnected = System.currentTimeMillis()) }
                    }
                    publish(mine, ConnectionState.Connected(devices.get(tv.id) ?: tv, tvFeatures, on))
                }
                msg.has(RemoteProtocol.FIELD_SET_VOLUME_LEVEL) -> msg.message(RemoteProtocol.FIELD_SET_VOLUME_LEVEL)?.let {
                    _volume.value = VolumeInfo(level = it.int(7), max = it.int(6), muted = it.bool(8))
                }
                msg.has(RemoteProtocol.FIELD_IME_KEY_INJECT) -> msg.message(RemoteProtocol.FIELD_IME_KEY_INJECT)?.let { ime ->
                    val app = ime.message(1)
                    val field = ime.message(2)
                    _ime.value = ImeField(
                        imeCounter = app?.int(1) ?: 0,
                        fieldCounter = field?.int(1) ?: 0,
                        text = field?.string(2).orEmpty(),
                        label = field?.string(6)?.takeIf { it.isNotBlank() },
                    )
                }
                msg.has(RemoteProtocol.FIELD_IME_SHOW_REQUEST) -> {
                    val field = msg.message(RemoteProtocol.FIELD_IME_SHOW_REQUEST)?.message(2)
                    if (field == null) _ime.value = null
                    else _ime.value = (_ime.value ?: ImeField(0, 0, "", null)).copy(fieldCounter = field.int(1))
                }
                msg.has(RemoteProtocol.FIELD_ERROR) -> Log.w(TAG, "remote_error from TV")
            }
        } } catch (e: Exception) {
            // Once the TV has accepted us, any failure is a dropped link, never a pairing problem.
            if (started && e !is CancellationException) throw RemoteError.Disconnected()
            throw e
        } finally {
            synchronized(this@ConnectionManager) { if (socket === s) socket = null }
            runCatching { s.close() }
        }
    }

    private suspend fun write(bytes: ByteArray) = writeLock.withLock {
        val s = socket ?: throw RemoteError.NotConnected()
        withContext(Dispatchers.IO) { writeDelimited(s.outputStream, bytes) }
    }

    private fun requireConnected(): ConnectionState.Connected =
        _state.value as? ConnectionState.Connected ?: throw RemoteError.NotConnected()

    /** Sends a key press. Throws [RemoteError] if the remote is not verified-connected. */
    suspend fun sendKey(keyCode: Int, direction: Int = RemoteProtocol.DIRECTION_SHORT) {
        val c = requireConnected()
        if (keyCode == KeyCode.POWER && !c.supports(RemoteProtocol.FEATURE_POWER)) throw RemoteError.Unsupported("La touche Power")
        transport?.let { t -> try { t.key(keyCode) } catch (e: Exception) { throw e.toRemoteError() }; return }
        try { write(RemoteProtocol.key(keyCode, direction)) } catch (e: Exception) { onWriteFailure(e) }
    }

    suspend fun sendText(text: String) {
        val c = requireConnected()
        if (!c.supports(RemoteProtocol.FEATURE_IME)) throw RemoteError.Unsupported("La saisie de texte")
        transport?.let { t -> try { t.text(text) } catch (e: Exception) { throw e.toRemoteError() }; return }
        val field = _ime.value ?: throw RemoteError.NoTextField()
        try { write(RemoteProtocol.imeText(field.imeCounter, field.fieldCounter, text)) } catch (e: Exception) { onWriteFailure(e) }
    }

    suspend fun openLink(link: String) {
        val c = requireConnected()
        if (!c.supports(RemoteProtocol.FEATURE_APP_LINK)) throw RemoteError.Unsupported("L'ouverture d'applications")
        transport?.let { t -> try { t.link(link) } catch (e: Exception) { throw e.toRemoteError() }; return }
        try { write(RemoteProtocol.appLink(link)) } catch (e: Exception) { onWriteFailure(e) }
    }

    private fun onWriteFailure(e: Exception): Nothing {
        closeSocket() // the read loop fails and triggers reconnection
        throw e.toRemoteError()
    }

    private fun closeSocket() {
        _ime.value = null
        runCatching { socket?.close() }
        socket = null
        transport?.let { runCatching { it.close() } }
        transport = null
    }

    companion object {
        private const val TAG = "ConnectionManager"
        private const val READ_TIMEOUT_MS = 20_000 // the TV pings every ~5 s; silence = dead link
        private const val MAX_DROPPED = 3
        const val PACKAGE = "com.lypix66.smartremoteai"
    }
}
