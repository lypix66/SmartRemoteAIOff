package com.lypix66.smartremoteai.diagnostics

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.lypix66.smartremoteai.core.toRemoteError
import com.lypix66.smartremoteai.discovery.DiscoveryRepository
import com.lypix66.smartremoteai.protocol.PairingProtocol
import com.lypix66.smartremoteai.protocol.RemoteProtocol
import com.lypix66.smartremoteai.security.TlsConnector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

enum class CheckStatus { OK, WARNING, ERROR, SKIPPED }

data class DiagnosticCheck(val title: String, val status: CheckStatus, val detail: String)

/** Step-by-step network checks that explain *why* a TV cannot be reached. */
class NetworkDiagnostics(context: Context, private val tls: TlsConnector) {
    private val connectivity = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    data class PhoneNetwork(val onWifi: Boolean, val address: Inet4Address?, val prefix: Int)

    fun phoneNetwork(): PhoneNetwork {
        val network = connectivity.activeNetwork
        val caps = network?.let { connectivity.getNetworkCapabilities(it) }
        val onWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true || caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        val link = network?.let { connectivity.getLinkProperties(it) }
        val v4 = link?.linkAddresses?.firstOrNull { it.address is Inet4Address }
        return PhoneNetwork(onWifi, v4?.address as? Inet4Address, v4?.prefixLength ?: 0)
    }

    suspend fun run(host: String?): List<DiagnosticCheck> = withContext(Dispatchers.IO) {
        val checks = mutableListOf<DiagnosticCheck>()
        val net = phoneNetwork()
        checks += if (net.onWifi) DiagnosticCheck("Wi-Fi du téléphone", CheckStatus.OK, "Connecté (${net.address?.hostAddress ?: "IP inconnue"}/${net.prefix})")
        else DiagnosticCheck("Wi-Fi du téléphone", CheckStatus.ERROR, "Le téléphone n'est pas sur un réseau Wi-Fi. Active le Wi-Fi et connecte-toi au même réseau que la TV.")

        if (host.isNullOrBlank()) {
            checks += DiagnosticCheck("Télévision", CheckStatus.SKIPPED, "Aucune adresse de TV à tester. Saisis une IP ou choisis une TV.")
            return@withContext checks
        }
        if (!DiscoveryRepository.isValidHost(host)) {
            checks += DiagnosticCheck("Adresse IP", CheckStatus.ERROR, "« $host » n'est pas une adresse IPv4 valide (ex. 192.168.1.42).")
            return@withContext checks
        }
        val tvAddr = InetAddress.getByName(host)
        val phone = net.address
        if (phone != null && net.prefix in 1..32) {
            val same = sameSubnet(phone, tvAddr, net.prefix)
            checks += if (same) DiagnosticCheck("Même réseau", CheckStatus.OK, "La TV $host est sur le même sous-réseau que le téléphone.")
            else DiagnosticCheck("Même réseau", CheckStatus.WARNING, "La TV $host n'est pas dans le sous-réseau du téléphone (${phone.hostAddress}/${net.prefix}). Vérifie que les deux sont sur le même Wi-Fi (pas de réseau invité, pas de répéteur isolé).")
        }

        checks += portScan(host)
        val (options, _) = DiscoveryRepository.probeAll(tls, host)
        checks += if (options.isNotEmpty()) DiagnosticCheck("Protocoles de télécommande", CheckStatus.OK, "Compatible via : " + options.joinToString { it.protocol.label } + ".")
        else DiagnosticCheck("Protocoles de télécommande", CheckStatus.ERROR, DiscoveryRepository.noProtocolMessage(null, false))

        val remote = tcp(host, RemoteProtocol.PORT)
        val pairing = tcp(host, PairingProtocol.PORT)
        checks += portCheck("Port de commande 6466", remote)
        checks += portCheck("Port d'appairage 6467", pairing)

        if (pairing == null) {
            val fp = runCatching { DiscoveryRepository.probeCompatibility(tls, host) }
            checks += fp.fold(
                { DiagnosticCheck("Service Android TV Remote", CheckStatus.OK, "Connexion sécurisée établie : TV compatible (empreinte ${it.take(12)}…).") },
                { DiagnosticCheck("Service Android TV Remote", CheckStatus.ERROR, it.toRemoteError().message ?: "Échec TLS") },
            )
        } else {
            val bothTimeout = remote is java.net.SocketTimeoutException && pairing is java.net.SocketTimeoutException
            checks += DiagnosticCheck(
                "Conclusion", CheckStatus.ERROR,
                if (bothTimeout) "Aucune réponse : TV éteinte/en veille profonde, mauvaise IP, ou isolation des appareils sur le Wi-Fi (« AP isolation », réseau invité)."
                else pairing.toRemoteError().message ?: "TV injoignable",
            )
        }
        checks
    }

    /** Identifies the TV platform from its open ports. */
    private suspend fun portScan(host: String): DiagnosticCheck = kotlinx.coroutines.coroutineScope {
        val results = KNOWN_PORTS.map { (port, label) -> async(Dispatchers.IO) { if (tcp(host, port, 1_500) == null) "$port ($label)" else null } }
        val open = results.awaitAll().filterNotNull()
        if (open.isEmpty()) DiagnosticCheck("Ports de la TV", CheckStatus.ERROR, "Aucun port connu ouvert : TV éteinte, mauvaise IP ou isolation Wi-Fi.")
        else DiagnosticCheck("Ports de la TV", CheckStatus.OK, "Ouverts : " + open.joinToString(", ") + ".\nEnvoie cette liste au développeur si la TV n'est pas reconnue.")
    }

    private fun portCheck(title: String, error: Exception?) =
        if (error == null) DiagnosticCheck(title, CheckStatus.OK, "Ouvert")
        else DiagnosticCheck(title, CheckStatus.ERROR, error.toRemoteError().message ?: "Fermé")

    /** null = port open. */
    private fun tcp(host: String, port: Int, timeoutMs: Int = 3_000): Exception? = try {
        Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }; null
    } catch (e: Exception) { e }

    companion object {
        val KNOWN_PORTS = listOf(
            6466 to "Android TV Remote", 6467 to "Appairage Android TV", 8060 to "Roku", 5555 to "ADB",
            4123 to "TCL nScreen", 8008 to "Google Cast", 8009 to "Google Cast", 1925 to "Philips", 1926 to "Philips",
            3000 to "LG webOS", 3001 to "LG webOS", 8001 to "Samsung", 8002 to "Samsung", 7345 to "Hisense VIDAA",
            36669 to "Hisense", 55000 to "Panasonic", 20060 to "Sony", 9080 to "TCL/DIAL", 56789 to "DIAL", 8080 to "HTTP",
            80 to "HTTP", 443 to "HTTPS", 1900 to "UPnP",
        )

        fun sameSubnet(a: InetAddress, b: InetAddress, prefix: Int): Boolean {
            val x = a.address; val y = b.address
            if (x.size != y.size) return false
            var bits = prefix
            for (i in x.indices) {
                if (bits <= 0) return true
                val mask = if (bits >= 8) 0xFF else (0xFF shl (8 - bits)) and 0xFF
                if ((x[i].toInt() and mask) != (y[i].toInt() and mask)) return false
                bits -= 8
            }
            return true
        }
    }
}
