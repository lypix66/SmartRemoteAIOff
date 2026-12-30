package com.lypix66.smartremoteai

import android.app.Application
import com.lypix66.smartremoteai.connection.ConnectionManager
import com.lypix66.smartremoteai.connection.LanLink
import com.lypix66.smartremoteai.connection.PairingSession
import com.lypix66.smartremoteai.data.SettingsRepository
import com.lypix66.smartremoteai.devices.DeviceRepository
import com.lypix66.smartremoteai.devices.SavedTv
import com.lypix66.smartremoteai.diagnostics.NetworkDiagnostics
import com.lypix66.smartremoteai.discovery.DiscoveryRepository
import com.lypix66.smartremoteai.net.LanNetwork
import com.lypix66.smartremoteai.security.ClientIdentity
import com.lypix66.smartremoteai.security.TlsConnector
import com.lypix66.smartremoteai.transport.AdbTransport
import com.lypix66.smartremoteai.transport.BluetoothHidManager
import com.lypix66.smartremoteai.transport.BluetoothTransport
import com.lypix66.smartremoteai.transport.FireTvTransport
import com.lypix66.smartremoteai.transport.Protocol
import com.lypix66.smartremoteai.transport.RokuTransport
import com.lypix66.smartremoteai.transport.TclTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Manual dependency container (simple, no DI framework needed). */
class AppContainer(app: Application) {
    val identity = ClientIdentity()
    val tls = TlsConnector(identity)
    val devices = DeviceRepository(app)
    val settings = SettingsRepository(app)
    val lan = LanNetwork(app).apply { start() }
    val discovery = DiscoveryRepository(app, tls, devices, lan)
    val diagnostics = NetworkDiagnostics(lan, tls)
    val bluetooth = BluetoothHidManager(app)
    private val lanLink = object : LanLink {
        override fun isUp() = lan.isUp()
        override suspend fun awaitUp() { lan.awaitUp() }
        override suspend fun locate(tv: SavedTv) = discovery.locate(tv)
    }
    val connection = ConnectionManager(tls, devices, settings, BuildConfig.VERSION_NAME, lanLink) { tv ->
        when (tv.protocol) {
            Protocol.ROKU -> RokuTransport(tv.host)
            Protocol.FIRE_TV -> FireTvTransport(tv.host, tv.token ?: "", tv.mac)
            Protocol.ADB -> AdbTransport(tv.host, identity)
            Protocol.TCL_NSCREEN -> TclTransport(tv.host)
            Protocol.BLUETOOTH -> BluetoothTransport(bluetooth, tv.host)
            Protocol.ANDROID_TV -> error("handled by ConnectionManager")
        }
    }
    init {
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            lan.wifi.collect { if (it != null) connection.onNetworkAvailable() }
        }
    }

    fun newPairingSession() = PairingSession(tls, identity, "SmartRemote AI (${android.os.Build.MODEL})")
}

class SmartRemoteApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
