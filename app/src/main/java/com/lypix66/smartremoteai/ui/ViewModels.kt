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
import com.lypix66.smartremoteai.protocol.RemoteProtocol
import com.lypix66.smartremoteai.security.TlsConnector
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private val AndroidViewModel.container get() = getApplication<SmartRemoteApp>().container

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val settings = container.settings.settings
    val hasDevices get() = container.devices.devices.value.isNotEmpty()
    fun completeOnboarding() = container.settings.update { it.copy(onboardingDone = true) }
    fun onForeground() = container.connection.resume()
    fun onBackground() = container.connection.pause()
}

class DiscoveryViewModel(app: Application) : AndroidViewModel(app) {
    val found = container.discovery.found
    val scanning = container.discovery.scanning
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    init { scan() }

    fun scan() {
        val net = container.diagnostics.phoneNetwork()
        _message.value = if (!net.onWifi) RemoteError.NoWifi().message else null
        container.discovery.scan()
    }

    fun addManual(ip: String): Boolean {
        val ok = container.discovery.addManual(ip)
        _message.value = if (ok) null else "Adresse IP invalide (exemple : 192.168.1.42)."
        return ok
    }

    fun connectSaved(id: String) { container.devices.get(id)?.let { container.connection.connect(it) } }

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
    private val session: PairingSession = container.newPairingSession()
    private val _state = MutableStateFlow<PairingUiState>(PairingUiState.Starting)
    val state: StateFlow<PairingUiState> = _state.asStateFlow()

    init { start() }

    fun start() {
        _state.value = PairingUiState.Starting
        viewModelScope.launch {
            _state.value = try {
                session.start(host); PairingUiState.WaitingCode()
            } catch (e: Exception) {
                PairingUiState.Failed(e.toRemoteError().message ?: "Erreur")
            }
        }
    }

    fun submit(code: String) {
        _state.value = PairingUiState.Submitting
        viewModelScope.launch {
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
