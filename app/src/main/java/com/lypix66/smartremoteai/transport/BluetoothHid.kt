package com.lypix66.smartremoteai.transport

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.lypix66.smartremoteai.core.RemoteError
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import kotlin.coroutines.resume

data class BtDevice(val address: String, val name: String)

/**
 * Makes the phone a Bluetooth keyboard + media remote (HID device profile, Android 9+).
 * Works without any network: the TV sees the phone as a Bluetooth accessory.
 */
@SuppressLint("MissingPermission", "NewApi")
class BluetoothHidManager(context: Context) {
    private val appContext = context.applicationContext
    private val adapter: BluetoothAdapter? = appContext.getSystemService(BluetoothManager::class.java)?.adapter
    private val executor = Executors.newSingleThreadExecutor()
    private var hid: BluetoothHidDevice? = null
    private val _registered = MutableStateFlow(false)
    val registered: StateFlow<Boolean> = _registered.asStateFlow()
    private val _connected = MutableStateFlow<BtDevice?>(null)
    /** Host (TV) currently connected to our HID device. */
    val connected: StateFlow<BtDevice?> = _connected.asStateFlow()
    private var connectedDevice: BluetoothDevice? = null

    fun hasPermission(): Boolean = Build.VERSION.SDK_INT < 31 ||
        appContext.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** null when usable, otherwise a user-readable reason. */
    fun unavailableReason(): String? = when {
        Build.VERSION.SDK_INT < 28 -> "Le mode Bluetooth nécessite Android 9 ou plus."
        adapter == null -> "Ce téléphone n'a pas de Bluetooth."
        !hasPermission() -> "Autorise l'accès « Appareils à proximité » pour utiliser le Bluetooth."
        adapter.isEnabled.not() -> "Active le Bluetooth du téléphone."
        else -> null
    }

    val phoneName: String get() = runCatching { adapter?.name }.getOrNull() ?: Build.MODEL

    fun bondedDevices(): List<BtDevice> = runCatching {
        adapter?.bondedDevices.orEmpty().map { BtDevice(it.address, it.name ?: it.address) }.sortedBy { it.name }
    }.getOrDefault(emptyList())

    private val callback by lazy { object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            _registered.value = registered
            if (!registered) { _connected.value = null; connectedDevice = null }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> { connectedDevice = device; _connected.value = BtDevice(device.address, device.name ?: device.address) }
                BluetoothProfile.STATE_DISCONNECTED -> if (connectedDevice?.address == device.address) { connectedDevice = null; _connected.value = null }
            }
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            hid?.replyReport(device, type, id, if (id.toInt() == REPORT_CONSUMER) ByteArray(2) else ByteArray(8))
        }
    } }

    /** Registers the HID app (idempotent). */
    suspend fun register() {
        unavailableReason()?.let { throw RemoteError.Other(it) }
        if (Build.VERSION.SDK_INT < 28) return
        val proxy = hid ?: suspendCancellableCoroutine<BluetoothHidDevice?> { cont ->
            val ok = adapter!!.getProfileProxy(appContext, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) { if (cont.isActive) cont.resume(proxy as BluetoothHidDevice) }
                override fun onServiceDisconnected(profile: Int) { hid = null; _registered.value = false; _connected.value = null }
            }, BluetoothProfile.HID_DEVICE)
            if (!ok && cont.isActive) cont.resume(null)
        }?.also { hid = it } ?: throw RemoteError.Other("Ce téléphone ne permet pas le mode clavier Bluetooth (profil HID indisponible).")
        if (_registered.value) return
        val sdp = BluetoothHidDeviceAppSdpSettings("SmartRemote AI", "Télécommande", "SmartRemote", BluetoothHidDevice.SUBCLASS1_COMBO, DESCRIPTOR)
        if (!proxy.registerApp(sdp, null, null, executor, callback)) throw RemoteError.Other("Impossible d'activer le mode Bluetooth (un autre clavier Bluetooth est peut-être actif).")
        withTimeoutOrNull(6_000) { registered.first { it } } ?: throw RemoteError.Other("Le Bluetooth n'a pas activé le mode télécommande.")
    }

    /** Asks a bonded TV to connect to our HID device. */
    suspend fun connect(address: String) {
        if (Build.VERSION.SDK_INT < 28) return
        if (_connected.value?.address == address) return
        val device = adapter?.getRemoteDevice(address) ?: throw RemoteError.Other("Adresse Bluetooth invalide.")
        hid?.connect(device)
        withTimeoutOrNull(15_000) { connected.first { it?.address == address } }
            ?: throw RemoteError.Other("La TV ne répond pas en Bluetooth. Vérifie qu'elle est allumée et que le téléphone est bien appairé (TV : Télécommandes et accessoires).")
    }

    fun unregister() {
        if (Build.VERSION.SDK_INT < 28) return
        runCatching { connectedDevice?.let { hid?.disconnect(it) } }
        runCatching { hid?.unregisterApp() }
        _registered.value = false; _connected.value = null; connectedDevice = null
    }

    private fun report(id: Int, data: ByteArray) {
        val device = connectedDevice ?: throw RemoteError.NotConnected()
        if (Build.VERSION.SDK_INT < 28) return
        val ok = hid?.sendReport(device, id, data) ?: false
        if (!ok) throw RemoteError.Disconnected()
    }

    suspend fun keyboard(usage: Int, shift: Boolean = false) {
        report(REPORT_KEYBOARD, byteArrayOf(if (shift) 0x02 else 0, 0, usage.toByte(), 0, 0, 0, 0, 0))
        delay(15)
        report(REPORT_KEYBOARD, ByteArray(8))
    }

    suspend fun consumer(usage: Int) {
        report(REPORT_CONSUMER, byteArrayOf((usage and 0xFF).toByte(), ((usage shr 8) and 0xFF).toByte()))
        delay(15)
        report(REPORT_CONSUMER, ByteArray(2))
    }

    companion object {
        private const val REPORT_KEYBOARD = 1
        private const val REPORT_CONSUMER = 2

        /** Keyboard (report 1) + consumer control (report 2). */
        val DESCRIPTOR = intArrayOf(
            0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, 0x01,
            0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
            0x95, 0x01, 0x75, 0x08, 0x81, 0x01,
            0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65, 0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81, 0x00,
            0xC0,
            0x05, 0x0C, 0x09, 0x01, 0xA1, 0x01, 0x85, 0x02,
            0x15, 0x00, 0x26, 0xFF, 0x03, 0x19, 0x00, 0x2A, 0xFF, 0x03, 0x75, 0x10, 0x95, 0x01, 0x81, 0x00,
            0xC0,
        ).map { it.toByte() }.toByteArray()
    }
}

/** Transport over the Bluetooth HID link. [address] = TV Bluetooth MAC. */
class BluetoothTransport(private val manager: BluetoothHidManager, private val address: String) : Transport {
    override val features = Transport.BASIC or com.lypix66.smartremoteai.protocol.RemoteProtocol.FEATURE_IME

    override suspend fun open(hint: (String) -> Unit) {
        hint("Connexion Bluetooth à la TV…")
        manager.register()
        manager.connect(address)
    }

    override suspend fun monitor() {
        manager.connected.first { it?.address != address }
        throw RemoteError.Disconnected()
    }

    override suspend fun key(code: Int) {
        val usage = KeyMaps.hid(code) ?: throw RemoteError.Unsupported("Cette touche en Bluetooth")
        if (usage >= 0) manager.keyboard(usage) else manager.consumer(-usage)
    }

    override suspend fun text(value: String) {
        var skipped = false
        value.forEach { c ->
            val k = KeyMaps.hidChar(c)
            if (k == null) skipped = true else manager.keyboard(k.first, k.second)
        }
        if (skipped) Log.w("BluetoothTransport", "some characters cannot be typed over HID")
        if (skipped) throw RemoteError.Other("Certains caractères (accents…) ne peuvent pas être tapés en Bluetooth.")
    }

    private var closed = false

    /** Once per transport: a late second close would cut the link opened by the next transport. */
    override fun close() {
        if (closed) return
        closed = true
        manager.unregister()
    }
}
