package com.lypix66.smartremoteai

import android.app.Application
import com.lypix66.smartremoteai.connection.ConnectionManager
import com.lypix66.smartremoteai.connection.PairingSession
import com.lypix66.smartremoteai.data.SettingsRepository
import com.lypix66.smartremoteai.devices.DeviceRepository
import com.lypix66.smartremoteai.diagnostics.NetworkDiagnostics
import com.lypix66.smartremoteai.discovery.DiscoveryRepository
import com.lypix66.smartremoteai.security.ClientIdentity
import com.lypix66.smartremoteai.security.TlsConnector

/** Manual dependency container (simple, no DI framework needed). */
class AppContainer(app: Application) {
    val identity = ClientIdentity()
    val tls = TlsConnector(identity)
    val devices = DeviceRepository(app)
    val settings = SettingsRepository(app)
    val discovery = DiscoveryRepository(app, tls, devices)
    val diagnostics = NetworkDiagnostics(app, tls)
    val connection = ConnectionManager(tls, devices, settings, BuildConfig.VERSION_NAME)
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
