package com.lypix66.smartremoteai.transport

import android.util.Log
import com.lypix66.smartremoteai.core.RemoteError
import com.lypix66.smartremoteai.core.toRemoteError
import com.lypix66.smartremoteai.protocol.KeyCode
import com.lypix66.smartremoteai.protocol.RemoteProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Proxy
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

/**
 * Amazon's local Fire TV control API, as used by the official Fire TV app (also TCL / Toshiba / Insignia
 * "Fire TV Edition" televisions). HTTPS on 8080 with a self-signed certificate, DIAL wake on 8009,
 * one-time 4-digit PIN pairing that yields a durable client token.
 * Protocol reference: github.com/AustrianCanvasSociety/firehose-remote, docs/protocol.md (MIT).
 */
object FireTvApi {
    const val PORT = 8080
    const val DIAL_PORT = 8009
    /** Constant on every device, not a secret: the real authentication is the client token. */
    const val API_KEY = "0987654321"

    data class Response(val code: Int, val body: String) {
        val description: String? get() = runCatching { JSONObject(body).optString("description") }.getOrNull()
    }

    private val trustAll = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
    private val sslFactory: SSLSocketFactory by lazy {
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustAll), SecureRandom()) }.socketFactory
    }

    /** Blocking HTTPS call. Throws IOException when the TV does not answer. */
    fun call(host: String, method: String, path: String, body: String? = null, token: String? = null, timeoutMs: Int = 2_500): Response {
        val c = URL("https://$host:$PORT$path").openConnection(Proxy.NO_PROXY) as HttpsURLConnection
        try {
            c.sslSocketFactory = sslFactory
            c.hostnameVerifier = HostnameVerifier { _, _ -> true } // self-signed cert on a LAN IP
            c.requestMethod = method
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.useCaches = false
            c.setRequestProperty("X-Api-Key", API_KEY)
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            token?.let { c.setRequestProperty("X-Client-Token", it) }
            if (method == "POST") {
                val bytes = (body ?: "").toByteArray()
                c.doOutput = true
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
            }
            val code = c.responseCode
            val text = runCatching { (if (code >= 400) c.errorStream else c.inputStream)?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
            return Response(code, text)
        } finally {
            c.disconnect()
        }
    }

    /** DIAL wake (plain HTTP, answered even while the TV idles). */
    fun dialWake(host: String) {
        runCatching { LanHttp.request(host, DIAL_PORT, "POST", "/apps/FireTVRemote", timeoutMs = 3_000) }
    }

    /**
     * True if the host runs the Fire TV remote service: DIAL app "FireTVRemote", or else the command API itself.
     * Commands only use the latter, so a TV whose DIAL service is silent can be controlled all the same.
     */
    suspend fun isFireTv(host: String): Boolean = withContext(Dispatchers.IO) {
        val dial = runCatching {
            val r = LanHttp.request(host, DIAL_PORT, "GET", "/apps/FireTVRemote", timeoutMs = 2_500)
            r.code == 200 && r.body.contains("FireTVRemote")
        }.getOrDefault(false)
        dial || commandApiAnswers(host)
    }

    /** 401/403 is what a phone that is not paired yet gets. Other codes can come from any web server. */
    private fun commandApiAnswers(host: String): Boolean =
        runCatching { call(host, "GET", "/v1/FireTV/status").code in setOf(200, 401, 403) }.getOrDefault(false)

    /** Any HTTP answer from the command API (even 403) means the TV is awake. */
    fun isAwake(host: String, timeoutMs: Int = 1_200): Boolean =
        runCatching { call(host, "GET", "/v1/FireTV/status", timeoutMs = timeoutMs); true }.getOrDefault(false)

    /** True if this TV recognises our [token], i.e. it is the TV we paired with (possibly at a new address). */
    fun acceptsToken(host: String, token: String): Boolean =
        runCatching { call(host, "GET", "/v1/FireTV", token = token).code in 200..299 }.getOrDefault(false)

    /** Wakes the TV (Wake-on-LAN if the MAC is known, then DIAL) and polls until the API answers. */
    suspend fun wake(host: String, mac: String?, deadlineMs: Long = 12_000): Boolean = withContext(Dispatchers.IO) {
        if (isAwake(host)) return@withContext true
        val end = System.currentTimeMillis() + deadlineMs
        var lastWake = 0L
        while (System.currentTimeMillis() < end) {
            if (System.currentTimeMillis() - lastWake > 2_400) {
                mac?.let { wakeOnLan(it, host) }
                dialWake(host)
                lastWake = System.currentTimeMillis()
            }
            if (isAwake(host)) return@withContext true
            delay(300)
        }
        false
    }

    fun wakeOnLan(mac: String, host: String) {
        val bytes = mac.split(':', '-').mapNotNull { it.toIntOrNull(16)?.toByte() }
        if (bytes.size != 6) return
        val packet = ByteArray(6) { 0xFF.toByte() } + ByteArray(16 * 6) { bytes[it % 6] }
        val subnetBroadcast = host.substringBeforeLast('.') + ".255"
        runCatching {
            DatagramSocket().use { s ->
                s.broadcast = true
                for (target in listOf("255.255.255.255", subnetBroadcast)) {
                    s.send(DatagramPacket(packet, packet.size, InetAddress.getByName(target), 9))
                }
            }
        }
    }

    /** Pairing step 1: the TV shows a 4-digit PIN (valid 5 minutes). */
    suspend fun displayPin(host: String, mac: String?, friendlyName: String) = withContext(Dispatchers.IO) {
        if (!wake(host, mac)) throw RemoteError.Other("La Fire TV ne répond pas. Allume-la avec sa télécommande, puis réessaie.")
        val r = try {
            call(host, "POST", "/v1/FireTV/pin/display", JSONObject().put("friendlyName", friendlyName).toString(), timeoutMs = 6_000)
        } catch (e: IOException) { throw e.toRemoteError() }
        if (r.code !in 200..299) throw RemoteError.Other("La Fire TV a refusé d'afficher un code (erreur ${r.code}).")
        Unit
    }

    /** Pairing step 2: returns the durable client token. */
    suspend fun verifyPin(host: String, pin: String): String = withContext(Dispatchers.IO) {
        repeat(3) { attempt ->
            val r = try {
                call(host, "POST", "/v1/FireTV/pin/verify", JSONObject().put("pin", pin).toString(), timeoutMs = 6_000)
            } catch (e: IOException) { throw e.toRemoteError() }
            if (r.code == 403 || r.code == 400 || r.code == 401) throw RemoteError.InvalidCode()
            if (r.code !in 200..299) throw RemoteError.Other("La Fire TV a répondu ${r.code}.")
            val token = r.description
            // "OK" means "accepted, token not minted yet": retry.
            if (!token.isNullOrBlank() && token != "OK") return@withContext token
            if (attempt < 2) delay(1_000)
        }
        throw RemoteError.Other("La Fire TV n'a pas confirmé l'appairage. Réessaie.")
    }

    fun action(code: Int): String? = when (code) {
        KeyCode.DPAD_UP -> "dpad_up"; KeyCode.DPAD_DOWN -> "dpad_down"; KeyCode.DPAD_LEFT -> "dpad_left"; KeyCode.DPAD_RIGHT -> "dpad_right"
        KeyCode.DPAD_CENTER, KeyCode.ENTER -> "select"
        KeyCode.HOME -> "home"; KeyCode.BACK -> "back"; KeyCode.MENU, KeyCode.SETTINGS -> "menu"
        KeyCode.VOLUME_UP -> "volume_up"; KeyCode.VOLUME_DOWN -> "volume_down"; KeyCode.VOLUME_MUTE -> "mute"
        KeyCode.POWER -> "power"; KeyCode.TV_INPUT -> "epg"
        else -> null
    }

    fun appPackage(app: String): String? = when (app) {
        "youtube" -> "com.amazon.firetv.youtube"; "netflix" -> "com.netflix.ninja"; "prime" -> "com.amazon.avod"; else -> null
    }
}

class FireTvTransport(private val host: String, private val token: String, private val mac: String?) : Transport {
    override var features = Transport.BASIC or RemoteProtocol.FEATURE_IME or RemoteProtocol.FEATURE_APP_LINK
        private set
    private val lock = Mutex()
    private val keys = Channel<Int>(capacity = 2, onBufferOverflow = BufferOverflow.DROP_LATEST)
    private var lastScan = 0L
    @Volatile private var switchedOff = false

    override suspend fun open(hint: (String) -> Unit) {
        if (!withContext(Dispatchers.IO) { FireTvApi.isAwake(host, 2_000) }) {
            hint("Réveil de la Fire TV…")
            if (!FireTvApi.wake(host, mac)) throw RemoteError.Other("La Fire TV ne répond pas (veille profonde ou éteinte). Allume-la avec sa télécommande ; ensuite l'application pourra la réveiller.")
        }
        val caps = request("GET", "/v1/FireTV")
        // Only an explicit "not supported" hides a control; a failed read hides nothing.
        runCatching {
            val o = JSONObject(caps.body)
            if (o.has("isVolumeControlsSupported") && !o.getBoolean("isVolumeControlsSupported")) features = features and RemoteProtocol.FEATURE_VOLUME.inv()
            if (o.optString("powerCapabilityLevelOfSupport") == "NotSupported") features = features and RemoteProtocol.FEATURE_POWER.inv()
        }
    }

    override suspend fun monitor() = coroutineScope {
        launch {
            for (code in keys) {
                // One key this TV does not know must not bring the whole connection down.
                try { press(code) } catch (e: RemoteError.Unsupported) { Log.w("FireTvTransport", "key $code: ${e.message}") }
            }
        }
        var failures = 0
        while (true) {
            delay(20_000)
            val awake = withContext(Dispatchers.IO) { FireTvApi.isAwake(host, 2_500) }
            // Silence is normal after the user switched the TV off. Reconnecting would wake it up again.
            failures = if (awake || switchedOff) 0 else failures + 1
            if (failures >= 3) throw RemoteError.Disconnected()
        }
    }

    override suspend fun key(code: Int) {
        if (FireTvApi.action(code) == null && code != KeyCode.MEDIA_PLAY_PAUSE && code != KeyCode.MEDIA_REWIND && code != KeyCode.MEDIA_FAST_FORWARD) {
            throw RemoteError.Unsupported("Cette touche sur Fire TV")
        }
        keys.trySend(code)
    }

    private suspend fun press(code: Int) {
        // Power while the TV sleeps = switch it on: wake it, and do not send "power" (that would switch it off again).
        if (code == KeyCode.POWER) {
            if (!withContext(Dispatchers.IO) { FireTvApi.isAwake(host) }) {
                switchedOff = false
                FireTvApi.wake(host, mac)
                return
            }
            switchedOff = !switchedOff
        } else switchedOff = false
        when (code) {
            KeyCode.MEDIA_PLAY_PAUSE -> request("POST", "/v1/media?action=play")
            KeyCode.MEDIA_REWIND, KeyCode.MEDIA_FAST_FORWARD -> {
                // Each scan raises the shuttle speed (1x, 2x, 3x…): ignore hold-repeats.
                if (System.currentTimeMillis() - lastScan < 800) return
                lastScan = System.currentTimeMillis()
                val dir = if (code == KeyCode.MEDIA_REWIND) "back" else "forward"
                request("POST", "/v1/media?action=scan", """{"direction":"$dir","durationInSeconds":"10","speed":"1"}""")
            }
            KeyCode.DPAD_CENTER, KeyCode.ENTER -> {
                // OK is a keyed press: keyDown, ~220 ms (what the official app uses), keyUp.
                request("POST", "/v1/FireTV?action=select", """{"keyActionType":"keyDown"}""")
                delay(220)
                request("POST", "/v1/FireTV?action=select", """{"keyActionType":"keyUp"}""")
            }
            // A body-less directional POST is one complete press: nothing is left held on the TV.
            else -> request("POST", "/v1/FireTV?action=" + FireTvApi.action(code))
        }
    }

    override suspend fun text(value: String) {
        value.forEach { c -> request("POST", "/v1/FireTV/text", JSONObject().put("text", c.toString()).toString()) }
    }

    override suspend fun link(url: String) {
        val pkg = AppShortcut.of(url)?.let { FireTvApi.appPackage(it) } ?: throw RemoteError.Unsupported("Cette application")
        request("POST", "/v1/FireTV/app/$pkg")
    }

    /** Authenticated call; wakes the TV and retries once if it does not answer (idle TV refuses port 8080). */
    private suspend fun request(method: String, path: String, body: String? = null): FireTvApi.Response = lock.withLock {
        withContext(Dispatchers.IO) {
            val r = try {
                FireTvApi.call(host, method, path, body, token, timeoutMs = 1_500)
            } catch (e: IOException) {
                if (!FireTvApi.wake(host, mac, deadlineMs = 6_000)) throw RemoteError.Timeout()
                try { FireTvApi.call(host, method, path, body, token, timeoutMs = 3_000) } catch (e2: IOException) { throw RemoteError.Disconnected() }
            }
            if (r.code == 403 && r.body.contains("token", ignoreCase = true)) throw RemoteError.NotPaired()
            if (r.code == 403 || r.code == 401) throw RemoteError.NotPaired()
            if (r.code == 404 || r.code == 405) throw RemoteError.Unsupported("Cette commande")
            r
        }
    }

    override fun close() { keys.close() }
}
