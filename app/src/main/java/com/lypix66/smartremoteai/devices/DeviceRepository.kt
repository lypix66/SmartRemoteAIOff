package com.lypix66.smartremoteai.devices

import android.content.Context
import com.lypix66.smartremoteai.transport.Protocol
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * A paired television. [id] is the SHA-256 fingerprint of the TV certificate seen during pairing,
 * so the TV stays recognised even if its IP address changes (DHCP).
 */
data class SavedTv(
    val id: String,
    val name: String,
    val host: String,
    val pairingCert: String,
    val remoteFingerprint: String? = null,
    val lastConnected: Long = 0L,
    val protocol: Protocol = Protocol.ANDROID_TV,
    /** Fire TV client token (obtained by PIN pairing). */
    val token: String? = null,
    /** MAC address for Wake-on-LAN, when the TV announces it. */
    val mac: String? = null,
)

class DeviceRepository(context: Context) {
    private val prefs = context.getSharedPreferences("devices", Context.MODE_PRIVATE)
    private val _devices = MutableStateFlow(load())
    val devices: StateFlow<List<SavedTv>> = _devices.asStateFlow()

    var lastDeviceId: String?
        get() = prefs.getString("last_device", null)
        set(value) { prefs.edit().putString("last_device", value).apply() }

    fun get(id: String): SavedTv? = _devices.value.firstOrNull { it.id == id }

    fun findByHost(host: String): SavedTv? = _devices.value.firstOrNull { it.host == host }

    @Synchronized
    fun upsert(tv: SavedTv) {
        val list = _devices.value.filterNot { it.id == tv.id || it.host == tv.host } + tv
        persist(list)
    }

    @Synchronized
    fun update(id: String, transform: (SavedTv) -> SavedTv) {
        val list = _devices.value.map { if (it.id == id) transform(it) else it }
        persist(list)
    }

    fun rename(id: String, name: String) = update(id) { it.copy(name = name.trim().ifBlank { it.name }) }

    @Synchronized
    fun delete(id: String) {
        persist(_devices.value.filterNot { it.id == id })
        if (lastDeviceId == id) lastDeviceId = null
    }

    private fun persist(list: List<SavedTv>) {
        val array = JSONArray()
        list.forEach { tv ->
            array.put(JSONObject().apply {
                put("id", tv.id); put("name", tv.name); put("host", tv.host); put("pairingCert", tv.pairingCert)
                put("remoteFingerprint", tv.remoteFingerprint ?: JSONObject.NULL); put("lastConnected", tv.lastConnected); put("protocol", tv.protocol.name)
                put("token", tv.token ?: JSONObject.NULL); put("mac", tv.mac ?: JSONObject.NULL)
            })
        }
        prefs.edit().putString("list", array.toString()).apply()
        _devices.value = list.sortedByDescending { it.lastConnected }
    }

    private fun load(): List<SavedTv> = runCatching {
        val array = JSONArray(prefs.getString("list", "[]"))
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            SavedTv(
                id = o.getString("id"), name = o.getString("name"), host = o.getString("host"),
                pairingCert = o.getString("pairingCert"),
                remoteFingerprint = if (o.isNull("remoteFingerprint")) null else o.getString("remoteFingerprint"),
                lastConnected = o.optLong("lastConnected"),
                token = if (o.isNull("token")) null else o.optString("token"),
                mac = if (o.isNull("mac")) null else o.optString("mac"),
                protocol = runCatching { Protocol.valueOf(o.optString("protocol", "ANDROID_TV")) }.getOrDefault(Protocol.ANDROID_TV),
            )
        }.sortedByDescending { it.lastConnected }
    }.getOrDefault(emptyList())
}
