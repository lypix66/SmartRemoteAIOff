package com.lypix66.smartremoteai.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.lypix66.smartremoteai.SmartRemoteApp
import com.lypix66.smartremoteai.connection.PairingSession
import com.lypix66.smartremoteai.core.RemoteError
import com.lypix66.smartremoteai.core.toRemoteError
import com.lypix66.smartremoteai.data.Settings
import com.lypix66.smartremoteai.devices.SavedTv
import com.lypix66.smartremoteai.diagnostics.DiagnosticCheck
import com.lypix66.smartremoteai.discovery.DiscoveredTv
import com.lypix66.smartremoteai.discovery.ProtocolOption
import com.lypix66.smartremoteai.transport.BtDevice
import com.lypix66.smartremoteai.transport.FireTvApi
import com.lypix66.smartremoteai.transport.Protocol
import com.lypix66.smartremoteai.protocol.RemoteProtocol
import com.lypix66.smartremoteai.security.TlsConnector
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val AndroidViewModel.container get() = getApplication<SmartRemoteApp>().container

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val settings = container.settings.settings
    val hasDevices get() = container.devices.devices.value.isNotEmpty()
    fun completeOnboarding() = container.settings.update { it.copy(onboardingDone = true) }
    fun onForeground() { container.lan.refresh(); container.connection.resume() }
    fun onBackground() = container.connection.pause()
}

class DiscoveryViewModel(app: Application) : AndroidViewModel(app) {
    val found = container.discovery.found
    val scanning = container.discovery.scanning
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        scan()
        // The Wi-Fi came (back) after the search started: search again without waiting for the user.
        viewModelScope.launch {
            container.lan.wifi.map { it != null }.distinctUntilChanged().drop(1).collect { up ->
                if (up) scan() else _message.value = RemoteError.NoWifi().message
            }
        }
    }

    fun scan() {
        val net = container.diagnostics.phoneNetwork()
        _message.value = if (!net.onWifi) RemoteError.NoWifi().message else null
        container.discovery.scan()
    }

    fun retry(tv: DiscoveredTv) = container.discovery.retry(tv.host)
    fun remove(tv: DiscoveredTv) = container.discovery.remove(tv.host)

    fun addManual(ip: String): Boolean {
        val ok = container.discovery.addManual(ip)
        _message.value = if (ok) null else "Adresse IP invalide (exemple : 192.168.1.42)."
        return ok
    }

    fun connectSaved(id: String) { container.devices.get(id)?.let { container.connection.connect(it) } }

    /** Saves a TV reachable through a non-Android-TV protocol (no PIN pairing exists for those) and connects. */
    fun useProtocol(tv: DiscoveredTv, option: ProtocolOption) {
        val saved = SavedTv(id = option.id, name = option.name ?: tv.name, host = tv.host, pairingCert = "", protocol = option.protocol)
        container.devices.upsert(saved)
        container.connection.connect(saved)
    }

    override fun onCleared() { container.discovery.stop() }
}

sealed interface PairingUiState {
    data object Starting : PairingUiState
    data class WaitingCode(val error: String? = null) : PairingUiState
    data object Submitting : PairingUiState
    data object Success : PairingUiState
    data class Failed(val error: String) : PairingUiState
}

class PairingViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    val host: String = checkNotNull(handle["host"])
    val name: String = handle.get<String>("name").orEmpty().ifBlank { "TV $host" }
    val protocol: Protocol = runCatching { Protocol.valueOf(handle.get<String>("proto") ?: "") }.getOrDefault(Protocol.ANDROID_TV)
    val isFireTv get() = protocol == Protocol.FIRE_TV
    val codeLength get() = if (isFireTv) 4 else 6
    val codeAlphabet get() = if (isFireTv) "0123456789" else "0123456789ABCDEF"
    private val session: PairingSession = container.newPairingSession()
    private val _state = MutableStateFlow<PairingUiState>(PairingUiState.Starting)
    val state: StateFlow<PairingUiState> = _state.asStateFlow()

    init { start() }

    fun start() {
        _state.value = PairingUiState.Starting
        viewModelScope.launch {
            _state.value = try {
                if (isFireTv) FireTvApi.displayPin(host, container.discovery.macFor(host), "SmartRemote AI")
                else session.start(host)
                PairingUiState.WaitingCode()
            } catch (e: Exception) {
                PairingUiState.Failed(e.toRemoteError().message ?: "Erreur")
            }
        }
    }

    fun submit(code: String) {
        _state.value = PairingUiState.Submitting
        viewModelScope.launch {
            if (isFireTv) {
                _state.value = try {
                    val token = FireTvApi.verifyPin(host, code)
                    val mac = container.discovery.macFor(host)
                    val tv = SavedTv(id = Protocol.FIRE_TV.idPrefix + (mac ?: host), name = name, host = host, pairingCert = "",
                        protocol = Protocol.FIRE_TV, token = token, mac = mac)
                    container.devices.upsert(tv)
                    container.connection.connect(tv)
                    PairingUiState.Success
                } catch (e: Exception) {
                    val err = e.toRemoteError()
                    if (err is RemoteError.InvalidCode) PairingUiState.WaitingCode(err.message) else PairingUiState.Failed(err.message ?: "Erreur")
                }
                return@launch
            }
            try {
                val cert = session.submit(code)
                val tv = SavedTv(
                    id = TlsConnector.fingerprint(cert), name = name, host = host,
                    pairingCert = TlsConnector.encode(cert),
                )
                container.devices.upsert(tv)
                container.connection.connect(tv)
                _state.value = PairingUiState.Success
            } catch (e: Exception) {
                val err = e.toRemoteError()
                // A mistyped code is caught locally: the TV still shows the code, the user can retry.
                _state.value = if (err is RemoteError.InvalidCode && session.isOpen) PairingUiState.WaitingCode(err.message)
                else PairingUiState.Failed(err.message ?: "Erreur")
            }
        }
    }

    override fun onCleared() { session.close() }
}

class RemoteViewModel(app: Application) : AndroidViewModel(app) {
    private val connection = container.connection
    val state = connection.state
    val volume = connection.volume
    val ime = connection.ime
    val settings: StateFlow<Settings> = container.settings.settings
    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val errors: SharedFlow<String> = _errors.asSharedFlow()

    fun key(code: Int, direction: Int = RemoteProtocol.DIRECTION_SHORT) = launchAction { connection.sendKey(code, direction) }
    fun text(value: String) = launchAction { connection.sendText(value) }
    fun link(value: String) = launchAction { connection.openLink(value) }
    fun reconnect() { connection.currentTv?.let { connection.connect(container.devices.get(it.id) ?: it) } ?: connection.resume() }

    private fun launchAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            try { block() } catch (e: Exception) { _errors.tryEmit(e.toRemoteError().message ?: "Erreur") }
        }
    }
}

class DevicesViewModel(app: Application) : AndroidViewModel(app) {
    val devices = container.devices.devices
    val state = container.connection.state
    fun connect(tv: SavedTv) = container.connection.connect(tv)
    fun disconnect() = container.connection.disconnect()
    fun rename(id: String, name: String) = container.devices.rename(id, name)
    fun delete(id: String) { container.connection.forget(id); container.devices.delete(id) }
}

class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    val settings = container.settings.settings
    fun update(transform: (Settings) -> Settings) = container.settings.update(transform)
    fun resetIdentity() {
        container.connection.disconnect()
        container.devices.devices.value.forEach { container.devices.delete(it.id) }
        container.identity.reset()
    }
}

class DiagnosticsViewModel(app: Application) : AndroidViewModel(app) {
    private val _checks = MutableStateFlow<List<DiagnosticCheck>>(emptyList())
    val checks: StateFlow<List<DiagnosticCheck>> = _checks.asStateFlow()
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()
    val defaultHost: String = container.connection.currentTv?.host
        ?: container.devices.lastDeviceId?.let { container.devices.get(it)?.host } ?: ""

    fun run(host: String) {
        if (_running.value) return
        _running.value = true
        viewModelScope.launch {
            _checks.value = try { container.diagnostics.run(host.trim()) } finally { _running.value = false }
        }
    }
}

class BluetoothViewModel(app: Application) : AndroidViewModel(app) {
    private val manager = container.bluetooth
    val connected = manager.connected
    val registered = manager.registered
    private val _bonded = MutableStateFlow<List<BtDevice>>(emptyList())
    val bonded: StateFlow<List<BtDevice>> = _bonded.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()
    val phoneName get() = manager.phoneName

    fun refresh() {
        _message.value = manager.unavailableReason()
        _bonded.value = if (manager.hasPermission()) manager.bondedDevices() else emptyList()
    }

    /** Activates the HID profile so the TV can find the phone as a Bluetooth accessory. */
    fun prepare() {
        viewModelScope.launch {
            container.connection.disconnect()
            try { manager.register(); _message.value = null } catch (e: Exception) { _message.value = e.toRemoteError().message }
            refresh()
        }
    }

    /** Connection success is observed through [connected] by the screen, which then calls [save]. */
    fun connect(device: BtDevice) {
        _busy.value = true
        viewModelScope.launch {
            try {
                manager.register()
                manager.connect(device.address)
            } catch (e: Exception) {
                _message.value = e.toRemoteError().message
            } finally { _busy.value = false }
        }
    }

    /** The TV connected by itself (pairing started from the TV): remember it. */
    fun save(device: BtDevice) {
        val tv = SavedTv(id = Protocol.BLUETOOTH.idPrefix + device.address, name = device.name, host = device.address, pairingCert = "", protocol = Protocol.BLUETOOTH)
        container.devices.upsert(tv)
        container.connection.connect(tv)
    }
}
