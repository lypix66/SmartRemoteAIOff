package com.lypix66.smartremoteai

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.RSAPublicKey
import java.util.Date
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.security.auth.x500.X500Principal

private val Ink = Color(0xFF090A10)
private val Panel = Color(0xFF151722)
private val Violet = Color(0xFF9D70FF)
private val TextSoft = Color(0xFFB9BBC8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Violet,
                secondary = Color(0xFFC2A5FF),
                background = Ink,
                surface = Panel,
                onBackground = Color.White,
                onSurface = Color.White,
            )) {
                SmartRemoteApp()
            }
        }
    }
}

private data class TvDevice(val name: String, val host: String)

@Composable
private fun SmartRemoteApp() {
    val context = LocalContext.current.applicationContext
    val controller = remember(context) { RemoteController(context) }
    var status by remember { mutableStateOf("Prêt à chercher ta télévision") }
    var devices by remember { mutableStateOf(emptyList<TvDevice>()) }
    var address by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var showCode by remember { mutableStateOf(false) }

    LaunchedEffect(controller) {
        controller.onStatus = { status = it }
        controller.onDevices = { devices = it }
        if (address.isBlank()) address = controller.lastHost.orEmpty()
    }
    DisposableEffect(controller) {
        onDispose { controller.close() }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("SMARTREMOTE", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
        Text("TCL • Android TV / Google TV", color = TextSoft, fontSize = 14.sp)
        Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Text(status, color = Color(0xFFC9B4FF), modifier = Modifier.padding(14.dp), fontSize = 14.sp)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = address,
                onValueChange = { address = it.trim() },
                label = { Text("Adresse IP de la TV") },
                placeholder = { Text("192.168.1.25") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                modifier = Modifier.weight(1f),
            )
            Button(onClick = { controller.discover() }, shape = RoundedCornerShape(14.dp)) {
                Text("Chercher")
            }
        }

        if (devices.isNotEmpty()) {
            Text("Télévisions trouvées", color = TextSoft, fontSize = 13.sp)
            devices.forEach { tv ->
                TextButton(onClick = { address = tv.host }, modifier = Modifier.fillMaxWidth()) {
                    Text("${tv.name}  •  ${tv.host}", color = Color.White, modifier = Modifier.fillMaxWidth())
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { controller.beginPairing(address) { code = ""; showCode = true } },
                enabled = address.isNotBlank(),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
            ) { Text("Appairer") }
            Button(
                onClick = { controller.connect(address) },
                enabled = address.isNotBlank(),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Panel),
            ) { Text("Connecter") }
        }

        Spacer(Modifier.height(2.dp))
        Text("TÉLÉCOMMANDE", color = TextSoft, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Row(horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) { RemoteKey("▲", 19, controller) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RemoteKey("◀", 21, controller, Modifier.weight(1f))
            RemoteKey("OK", 23, controller, Modifier.weight(1f), highlighted = true)
            RemoteKey("▶", 22, controller, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RemoteKey("Retour", 4, controller, Modifier.weight(1f))
            RemoteKey("▼", 20, controller, Modifier.weight(1f))
            RemoteKey("Accueil", 3, controller, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            RemoteKey("− Volume", 25, controller, Modifier.weight(1f))
            RemoteKey("Muet", 164, controller, Modifier.weight(1f))
            RemoteKey("+ Volume", 24, controller, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            RemoteKey("Menu", 82, controller, Modifier.weight(1f))
            RemoteKey("Marche / veille", 26, controller, Modifier.weight(1f))
        }

        Text("Applications", color = TextSoft, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            AppButton("YouTube", "https://www.youtube.com", controller, Modifier.weight(1f))
            AppButton("Netflix", "https://www.netflix.com", controller, Modifier.weight(1f))
            AppButton("Prime", "https://app.primevideo.com", controller, Modifier.weight(1f))
        }
        Text("Le téléphone et la TV doivent être sur le même Wi-Fi. L’appairage demande le code affiché par la télévision.", color = TextSoft, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))
    }

    if (showCode) {
        AlertDialog(
            onDismissRequest = { showCode = false },
            title = { Text("Code affiché sur la TV") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Saisis les 6 caractères affichés par ta télévision TCL.", color = TextSoft)
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it.filter { ch -> ch.isLetterOrDigit() }.take(6).uppercase() },
                        label = { Text("Code à 6 caractères") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { controller.finishPairing(code); showCode = false }, enabled = code.length == 6) { Text("Valider") }
            },
            dismissButton = { TextButton(onClick = { controller.cancelPairing(); showCode = false }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun RemoteKey(label: String, code: Int, controller: RemoteController, modifier: Modifier = Modifier.width(112.dp), highlighted: Boolean = false) {
    Button(
        onClick = { controller.sendKey(code) },
        modifier = modifier.height(54.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = if (highlighted) Violet else Panel),
    ) {
        Text(label, color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun AppButton(label: String, link: String, controller: RemoteController, modifier: Modifier) {
    Button(onClick = { controller.openApp(link) }, modifier = modifier.height(48.dp), shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = Panel)) {
        Text(label, color = Color.White, fontSize = 12.sp)
    }
}

private class RemoteController(private val context: Context) : Closeable {
    private val main = Handler(Looper.getMainLooper())
    private val io: ExecutorService = Executors.newCachedThreadPool()
    private val writer: ExecutorService = Executors.newSingleThreadExecutor()
    private val prefs = context.getSharedPreferences("smartremote", Context.MODE_PRIVATE)
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifi = context.getSystemService(Context.WIFI_SERVICE) as WifiManager
    @Volatile var onStatus: ((String) -> Unit)? = null
    @Volatile var onDevices: ((List<TvDevice>) -> Unit)? = null
    val lastHost: String? get() = prefs.getString("last_host", null)
    @Volatile private var pending: PairingTunnel? = null
    @Volatile private var liveSocket: SSLSocket? = null
    @Volatile private var activeFeatures = 0
    private var discovery: NsdManager.DiscoveryListener? = null
    private var multicast: WifiManager.MulticastLock? = null
    private val found = LinkedHashMap<String, TvDevice>()

    fun discover() {
        stopDiscovery()
        synchronized(found) { found.clear() }
        onDevices?.invoke(emptyList())
        try {
            multicast = wifi.createMulticastLock("SmartRemoteAI-mdns").apply { setReferenceCounted(false); acquire() }
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) = postStatus("Recherche des télévisions sur le Wi-Fi…")
                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (!serviceInfo.serviceType.contains("androidtvremote2", ignoreCase = true)) return
                    @Suppress("DEPRECATION")
                    nsd.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val host = info.host?.hostAddress ?: return
                            val device = TvDevice(info.serviceName.ifBlank { "Android TV" }, host)
                            synchronized(found) { found[host] = device }
                            val copy = synchronized(found) { found.values.toList() }
                            main.post { onDevices?.invoke(copy); postStatus("Télévision trouvée : ${device.name}") }
                        }
                    })
                }
                override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
                override fun onDiscoveryStopped(serviceType: String) = releaseMulticast()
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    stopDiscovery(); postStatus("Recherche impossible (code $errorCode). Saisis l’adresse IP de la TV.")
                }
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                    runCatching { nsd.stopServiceDiscovery(this) }; releaseMulticast()
                }
            }
            discovery = listener
            nsd.discoverServices(MDNS_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            main.postDelayed({ stopDiscovery(); if (found.isEmpty()) postStatus("Aucune TV détectée. Saisis son adresse IP.") else postStatus("Recherche terminée") }, 10_000)
        } catch (e: Exception) {
            releaseMulticast()
            postStatus("Recherche réseau indisponible : ${e.localizedMessage ?: "vérifie le Wi-Fi"}")
        }
    }

    @Suppress("DEPRECATION")
    private fun stopDiscovery() {
        val listener = discovery
        discovery = null
        if (listener != null) runCatching { nsd.stopServiceDiscovery(listener) }
        releaseMulticast()
    }

    private fun releaseMulticast() {
        runCatching { multicast?.let { if (it.isHeld) it.release() } }
        multicast = null
    }

    fun beginPairing(host: String, onCodeReady: () -> Unit) {
        val address = host.trim()
        if (address.isBlank()) { postStatus("Saisis l’adresse IP de la TV."); return }
        postStatus("Connexion à ${address}:6467 pour l’appairage…")
        io.execute {
            var opening: PairingTunnel? = null
            try {
                pending?.close()
                val session = PairingTunnel(address, tlsSocket(address, PAIRING_PORT, 120_000), clientKeyStore().getCertificate(CLIENT_ALIAS) as X509Certificate)
                opening = session
                session.begin()
                pending = session
                postStatus("Code demandé à la TV. Regarde l’écran et saisis-le ici.")
                main.post { onCodeReady() }
            } catch (e: Exception) {
                opening?.close()
                postStatus("Appairage impossible : ${friendlyError(e)}")
            }
        }
    }

    fun finishPairing(code: String) {
        val session = pending
        if (session == null) { postStatus("Relance l’appairage et réessaie."); return }
        io.execute {
            try {
                session.complete(code)
                val certificate = Base64.encodeToString(session.serverCertificate.encoded, Base64.NO_WRAP)
                prefs.edit().putString("last_host", session.host).putString("tv_cert_${session.host}", certificate).apply()
                pending = null
                session.close()
                postStatus("Télévision appairée. Connexion…")
                try { connectBlocking(session.host) }
                catch (e: Exception) { postStatus("TV appairée, mais connexion impossible : ${friendlyError(e)}") }
            } catch (e: Exception) {
                pending = null
                session.close()
                postStatus("Appairage refusé : ${friendlyError(e)}. Relance le couplage si le code est expiré.")
            }
        }
    }

    fun cancelPairing() {
        pending?.close(); pending = null
        postStatus("Appairage annulé")
    }

    fun connect(host: String) {
        val address = host.trim()
        if (address.isBlank()) { postStatus("Saisis l’adresse IP de la TV."); return }
        io.execute {
            try {
                postStatus("Connexion sécurisée à la TV…")
                liveSocket?.close()
                connectBlocking(address)
            } catch (e: Exception) {
                postStatus("Connexion impossible : ${friendlyError(e)}. Appaire d’abord cette TV.")
            }
        }
    }

    private fun connectBlocking(host: String) {
        val pinned = pinnedCertificate(host) ?: error("TV non appairée. Lance Appairer en premier.")
        val socket = tlsSocket(host, REMOTE_PORT, 45_000, pinned)
        liveSocket = socket
        activeFeatures = 0
        postStatus("Connecté au service de la TV, initialisation…")
        while (!socket.isClosed) {
            val message = ProtoMessage.parse(readDelimited(socket.inputStream))
            when {
                message.bytes(1) != null -> {
                    val configure = ProtoMessage.parse(message.bytes(1)!!)
                    val supported = configure.int(1).toInt()
                    activeFeatures = supported and WANTED_FEATURES
                    val info = ProtoWriter()
                        .string(1, "Android Phone")
                        .string(2, "SmartRemote AI")
                        .int(3, 1)
                        .string(4, "1")
                        .string(5, PACKAGE_NAME)
                        .string(6, "1.0")
                        .toByteArray()
                    val response = ProtoWriter().int(1, activeFeatures).bytes(2, info).toByteArray()
                    sendRemote(ProtoWriter().bytes(1, response).toByteArray())
                }
                message.bytes(2) != null -> {
                    val response = ProtoWriter().int(1, activeFeatures).toByteArray()
                    sendRemote(ProtoWriter().bytes(2, response).toByteArray())
                }
                message.bytes(8) != null -> {
                    val ping = ProtoMessage.parse(message.bytes(8)!!)
                    val response = ProtoWriter().int(1, ping.int(1).toInt()).toByteArray()
                    sendRemote(ProtoWriter().bytes(9, response).toByteArray())
                }
                message.bytes(40) != null -> postStatus("Télé connectée • télécommande prête")
                message.bytes(3) != null -> postStatus("La TV a refusé une commande du protocole.")
            }
        }
        if (liveSocket === socket) liveSocket = null
    }

    fun sendKey(keyCode: Int) {
        val key = ProtoWriter().int(1, keyCode).int(2, 3).toByteArray()
        sendRemote(ProtoWriter().bytes(10, key).toByteArray())
    }

    fun openApp(link: String) {
        val request = ProtoWriter().string(1, link).toByteArray()
        sendRemote(ProtoWriter().bytes(90, request).toByteArray())
    }

    private fun sendRemote(message: ByteArray) {
        writer.execute {
            try {
                val socket = liveSocket ?: return@execute
                synchronized(socket) { writeDelimited(socket.outputStream, message) }
            } catch (e: Exception) {
                postStatus("Connexion interrompue : ${friendlyError(e)}")
            }
        }
    }

    private fun tlsSocket(host: String, port: Int, timeout: Int, expectedServerCertificate: X509Certificate? = null): SSLSocket {
        val store = clientKeyStore()
        val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, null) }
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val expected = expectedServerCertificate ?: return
                val actual = chain?.firstOrNull() ?: throw CertificateException("Certificat TV absent")
                if (!MessageDigest.isEqual(actual.encoded, expected.encoded)) throw CertificateException("Le certificat TV a changé; relance le code de connexion")
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val context = SSLContext.getInstance("TLS").apply { init(keyManagers.keyManagers, arrayOf(trustAll), SecureRandom()) }
        val socket = context.socketFactory.createSocket() as SSLSocket
        val enabled = socket.supportedProtocols.filter { it == "TLSv1.2" || it == "TLSv1.3" }.toTypedArray()
        if (enabled.isNotEmpty()) socket.enabledProtocols = enabled
        socket.connect(InetSocketAddress(host, port), 8_000)
        socket.soTimeout = timeout
        socket.startHandshake()
        return socket
    }

    private fun clientKeyStore(): KeyStore {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!store.containsAlias(CLIENT_ALIAS)) {
            val now = System.currentTimeMillis()
            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore")
            generator.initialize(
                KeyGenParameterSpec.Builder(CLIENT_ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setKeySize(2048)
                    .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
                    .setCertificateSubject(X500Principal("CN=SmartRemoteAI"))
                    .setCertificateSerialNumber(BigInteger.ONE)
                    .setCertificateNotBefore(Date(now - 60_000))
                    .setCertificateNotAfter(Date(now + CERT_VALIDITY_MS))
                    .build(),
            )
            generator.generateKeyPair()
        }
        return store
    }

    private fun pinnedCertificate(host: String): X509Certificate? {
        val encoded = prefs.getString("tv_cert_$host", null) ?: return null
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        return CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(bytes)) as X509Certificate
    }

    private fun postStatus(value: String) { main.post { onStatus?.invoke(value) } }

    private fun friendlyError(error: Throwable): String {
        val message = error.localizedMessage.orEmpty()
        return when {
            message.contains("timed out", true) -> "délai dépassé, vérifie que la TV est allumée et sur le même Wi-Fi"
            message.contains("refused", true) -> "la TV refuse la connexion; vérifie que le service Android TV Remote est activé"
            message.isBlank() -> error.javaClass.simpleName
            else -> message.take(160)
        }
    }

    override fun close() {
        stopDiscovery()
        pending?.close(); pending = null
        runCatching { liveSocket?.close() }; liveSocket = null
        io.shutdownNow(); writer.shutdownNow()
        onStatus = null; onDevices = null
    }

    companion object {
        private const val CLIENT_ALIAS = "smartremote-ai-client"
        private const val MDNS_TYPE = "_androidtvremote2._tcp."
        private const val PAIRING_PORT = 6467
        private const val REMOTE_PORT = 6466
        private const val PACKAGE_NAME = "com.lypix66.smartremoteai"
        private const val CERT_VALIDITY_MS = 315_360_000_000L
        private const val WANTED_FEATURES = (1 shl 0) or (1 shl 1) or (1 shl 5) or (1 shl 6) or (1 shl 9)
    }
}

private class PairingTunnel(val host: String, private val socket: SSLSocket, private val clientCertificate: X509Certificate) : Closeable {
    val serverCertificate = socket.session.peerCertificates.firstOrNull() as? X509Certificate
        ?: throw IllegalStateException("Le certificat de la TV n’est pas disponible")

    fun begin() {
        sendPairing(10, ProtoWriter().string(1, "atvremote").string(2, "SmartRemote AI").toByteArray())
        while (true) {
            val message = ProtoMessage.parse(readDelimited(socket.inputStream))
            checkStatus(message)
            when {
                message.bytes(11) != null -> {
                    val encoding = ProtoWriter().int(1, 3).int(2, 6).toByteArray()
                    val options = ProtoWriter().bytes(1, encoding).int(3, 1).toByteArray()
                    sendPairing(20, options)
                }
                message.bytes(20) != null -> {
                    val encoding = ProtoWriter().int(1, 3).int(2, 6).toByteArray()
                    val configuration = ProtoWriter().bytes(1, encoding).int(2, 1).toByteArray()
                    sendPairing(30, configuration)
                }
                message.bytes(31) != null -> return
                else -> throw IllegalStateException("Réponse d’appairage inattendue")
            }
        }
    }

    fun complete(rawCode: String) {
        val code = rawCode.trim().uppercase()
        require(code.length == 6 && code.all { it in "0123456789ABCDEF" }) { "Le code doit contenir 6 caractères hexadécimaux." }
        val codeBytes = ByteArray(3) { index -> code.substring(index * 2, index * 2 + 2).toInt(16).toByte() }
        val clientKey = clientCertificate.publicKey as? RSAPublicKey ?: error("Clé client RSA indisponible")
        val serverKey = serverCertificate.publicKey as? RSAPublicKey ?: error("Clé TV RSA indisponible")
        val digest = MessageDigest.getInstance("SHA-256").apply {
            update(unsigned(clientKey.modulus)); update(unsigned(clientKey.publicExponent))
            update(unsigned(serverKey.modulus)); update(unsigned(serverKey.publicExponent))
            update(codeBytes, 1, 2)
        }.digest()
        require(digest[0] == codeBytes[0]) { "Le code saisi semble incorrect." }
        val secret = ProtoWriter().bytes(1, digest).toByteArray()
        sendPairing(40, secret)
        val reply = ProtoMessage.parse(readDelimited(socket.inputStream))
        checkStatus(reply)
        check(reply.bytes(41) != null) { "La TV n’a pas confirmé l’appairage." }
    }

    private fun sendPairing(field: Int, payload: ByteArray) {
        val outer = ProtoWriter().int(1, 2).int(2, 200).bytes(field, payload).toByteArray()
        writeDelimited(socket.outputStream, outer)
    }

    private fun checkStatus(message: ProtoMessage) {
        val status = message.int(2)
        if (status != 0L && status != 200L) throw IllegalStateException("La TV a rejeté l’appairage (état $status).")
    }

    override fun close() { runCatching { socket.close() } }
}

private data class ProtoField(val number: Long? = null, val bytes: ByteArray? = null)

private class ProtoMessage(private val fields: Map<Int, List<ProtoField>>) {
    fun int(tag: Int): Long = fields[tag]?.firstOrNull()?.number ?: 0L
    fun bytes(tag: Int): ByteArray? = fields[tag]?.firstOrNull()?.bytes

    companion object {
        fun parse(data: ByteArray): ProtoMessage {
            val fields = LinkedHashMap<Int, MutableList<ProtoField>>()
            var offset = 0
            while (offset < data.size) {
                val key = readVarint(data, offset); offset = key.second
                val tag = (key.first ushr 3).toInt()
                val wire = (key.first and 7).toInt()
                require(tag > 0) { "Protobuf field invalide" }
                val value = when (wire) {
                    0 -> { val n = readVarint(data, offset); offset = n.second; ProtoField(number = n.first) }
                    1 -> { require(offset + 8 <= data.size); offset += 8; ProtoField() }
                    2 -> {
                        val n = readVarint(data, offset); offset = n.second
                        val size = n.first.toInt(); require(size >= 0 && offset + size <= data.size)
                        val bytes = data.copyOfRange(offset, offset + size); offset += size; ProtoField(bytes = bytes)
                    }
                    5 -> { require(offset + 4 <= data.size); offset += 4; ProtoField() }
                    else -> error("Protobuf wire type non pris en charge")
                }
                fields.getOrPut(tag) { ArrayList() }.add(value)
            }
            return ProtoMessage(fields)
        }
    }
}

private class ProtoWriter {
    private val out = ByteArrayOutputStream()
    fun int(tag: Int, value: Int): ProtoWriter = apply { writeVarint(out, (tag.toLong() shl 3)); writeVarint(out, value.toLong()) }
    fun bytes(tag: Int, value: ByteArray): ProtoWriter = apply {
        writeVarint(out, (tag.toLong() shl 3) or 2L); writeVarint(out, value.size.toLong()); out.write(value)
    }
    fun string(tag: Int, value: String): ProtoWriter = bytes(tag, value.toByteArray(Charsets.UTF_8))
    fun toByteArray(): ByteArray = out.toByteArray()
}

private fun writeVarint(out: OutputStream, raw: Long) {
    var value = raw
    while ((value and -128L) != 0L) { out.write(((value and 127L) or 128L).toInt()); value = value ushr 7 }
    out.write(value.toInt())
}

private fun readVarint(data: ByteArray, start: Int): Pair<Long, Int> {
    var offset = start
    var shift = 0
    var result = 0L
    while (shift < 64) {
        require(offset < data.size) { "Protobuf tronqué" }
        val byte = data[offset++].toInt() and 255
        result = result or ((byte and 127).toLong() shl shift)
        if ((byte and 128) == 0) return result to offset
        shift += 7
    }
    error("Varint invalide")
}

private fun readVarint(input: InputStream): Long {
    var shift = 0
    var result = 0L
    while (shift < 64) {
        val byte = input.read()
        if (byte < 0) throw EOFException("TV déconnectée")
        result = result or ((byte and 127).toLong() shl shift)
        if ((byte and 128) == 0) return result
        shift += 7
    }
    throw IllegalStateException("Préfixe varint invalide")
}

private fun readDelimited(input: InputStream): ByteArray {
    val size = readVarint(input)
    require(size >= 1L && size <= 1_048_576L) { "Taille de message TV invalide" }
    val result = ByteArray(size.toInt())
    var offset = 0
    while (offset < result.size) {
        val count = input.read(result, offset, result.size - offset)
        if (count < 0) throw EOFException("Message TV tronqué")
        offset += count
    }
    return result
}

private fun writeDelimited(output: OutputStream, message: ByteArray) {
    writeVarint(output, message.size.toLong())
    output.write(message)
    output.flush()
}

private fun unsigned(value: BigInteger): ByteArray {
    val raw = value.toByteArray()
    return if (raw.size > 1 && raw[0] == 0.toByte()) raw.copyOfRange(1, raw.size) else raw
}
