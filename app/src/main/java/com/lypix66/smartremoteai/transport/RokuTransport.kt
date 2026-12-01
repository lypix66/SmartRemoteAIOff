package com.lypix66.smartremoteai.transport

import com.lypix66.smartremoteai.core.RemoteError
import com.lypix66.smartremoteai.core.toRemoteError
import com.lypix66.smartremoteai.protocol.RemoteProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.URLEncoder

/** Roku External Control Protocol (TCL Roku TV): HTTP on port 8060, no pairing. */
class RokuTransport(private val host: String) : Transport {
    override val features = Transport.BASIC or RemoteProtocol.FEATURE_IME or RemoteProtocol.FEATURE_APP_LINK
    override var poweredOn = true
        private set

    data class Info(val name: String, val serial: String?, val powerOn: Boolean)

    override suspend fun open(hint: (String) -> Unit) {
        poweredOn = deviceInfo(host).powerOn
    }

    override suspend fun monitor() {
        var failures = 0
        while (true) {
            delay(10_000)
            failures = try { poweredOn = deviceInfo(host).powerOn; 0 } catch (e: Exception) { failures + 1 }
            if (failures >= 2) throw RemoteError.Disconnected()
        }
    }

    override suspend fun key(code: Int) {
        val name = KeyMaps.roku(code) ?: throw RemoteError.Unsupported("Cette touche")
        post("/keypress/$name")
    }

    override suspend fun text(value: String) {
        value.forEach { c -> post("/keypress/Lit_" + URLEncoder.encode(c.toString(), "UTF-8")) }
    }

    override suspend fun link(url: String) {
        val id = AppShortcut.of(url)?.let { KeyMaps.rokuChannel(it) } ?: throw RemoteError.Unsupported("Cette application")
        post("/launch/$id")
    }

    private suspend fun post(path: String) = withContext(Dispatchers.IO) {
        val r = try { LanHttp.request(host, PORT, "POST", path) } catch (e: Exception) { throw e.toRemoteError() }
        when (r.code) {
            in 200..299 -> Unit
            403 -> throw RemoteError.Other(CONTROL_DISABLED)
            404 -> throw RemoteError.Unsupported("Cette commande")
            else -> throw RemoteError.Other("La TV Roku a répondu ${r.code}.")
        }
    }

    override fun close() = Unit

    companion object {
        const val PORT = 8060
        const val CONTROL_DISABLED = "La TV bloque le contrôle à distance. Sur la TV : Paramètres → Système → Paramètres système avancés → Contrôle par applications mobiles → Accès réseau : « Par défaut » ou « Permissif »."

        /** Throws if the host is not a Roku device. */
        suspend fun deviceInfo(host: String): Info = withContext(Dispatchers.IO) {
            val r = try { LanHttp.request(host, PORT, "GET", "/query/device-info") } catch (e: Exception) { throw e.toRemoteError() }
            if (r.code == 403) throw RemoteError.Other(CONTROL_DISABLED)
            if (r.code != 200 || !r.body.contains("<device-info")) throw RemoteError.Other("Ce n'est pas un appareil Roku.")
            Info(
                name = LanHttp.tag(r.body, "user-device-name")?.takeIf { it.isNotBlank() }
                    ?: LanHttp.tag(r.body, "friendly-device-name") ?: LanHttp.tag(r.body, "model-name") ?: "Roku TV",
                serial = LanHttp.tag(r.body, "serial-number"),
                powerOn = LanHttp.tag(r.body, "power-mode")?.equals("PowerOn", true) ?: true,
            )
        }
    }
}
