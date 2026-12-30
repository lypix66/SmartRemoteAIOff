package com.lypix66.smartremoteai.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.net.NetworkInterface

/** An IPv4 network the phone is directly attached to. */
data class LanSubnet(val address: Inet4Address, val prefix: Int)

/**
 * Follows the Wi-Fi (or Ethernet) network and routes the whole process through it.
 *
 * Android sends an app's traffic to the *default* network, which is mobile data whenever the Wi-Fi has no
 * validated Internet access (box rebooting, captive portal, weak signal), or a VPN / ad blocker. The TV is then
 * unreachable although the phone does show a Wi-Fi icon. This app only ever talks to the LAN, so binding the
 * process is safe.
 */
class LanNetwork(context: Context) {
    private val connectivity = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val _wifi = MutableStateFlow<Network?>(null)
    val wifi: StateFlow<Network?> = _wifi.asStateFlow()

    fun start() {
        refresh()
        // No INTERNET capability required on purpose: a Wi-Fi without Internet still reaches the TV.
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .build()
        runCatching {
            connectivity.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = refresh()
                override fun onLost(network: Network) = refresh(lost = network)
            })
        }.onFailure { Log.w(TAG, "network callback unavailable: ${it.message}") }
    }

    /** Re-reads the current networks. Also called when the app returns to the foreground, where callbacks may lag. */
    @Synchronized
    @Suppress("DEPRECATION") // allNetworks: the only synchronous way to see a Wi-Fi that is not the default network
    fun refresh(lost: Network? = null) {
        val candidates = connectivity.allNetworks.filter { it != lost }.mapNotNull { n ->
            val caps = connectivity.getNetworkCapabilities(n) ?: return@mapNotNull null
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@mapNotNull null
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> n to 0
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> n to 1
                else -> null
            }
        }
        val current = _wifi.value
        val best = candidates.minByOrNull { (n, rank) -> rank * 2 + if (n == current) 0 else 1 }?.first
        // Returns false (and changes nothing) when a VPN forbids bypassing it: we then keep the default route.
        val bound = runCatching { connectivity.bindProcessToNetwork(best) }.getOrDefault(false)
        if (!bound) Log.w(TAG, "could not bind to $best")
        _wifi.value = best
    }

    /** Subnets where a TV can be: the Wi-Fi, or the phone's own hotspot when there is no Wi-Fi. */
    fun subnets(): List<LanSubnet> = wifi.value?.let { connectivity.getLinkProperties(it) }?.subnets()?.takeIf { it.isNotEmpty() } ?: hotspots()

    fun isUp(): Boolean = wifi.value != null || hotspots().isNotEmpty()

    /** Waits for the Wi-Fi (e.g. phone just unlocked). [timeoutMs] null = as long as needed. */
    suspend fun awaitUp(timeoutMs: Long? = null): Boolean {
        if (isUp()) return true
        if (timeoutMs == null) wifi.first { it != null } else withTimeoutOrNull(timeoutMs) { wifi.first { it != null } }
        return isUp()
    }

    private fun LinkProperties.subnets() = linkAddresses.mapNotNull { a -> (a.address as? Inet4Address)?.let { LanSubnet(it, a.prefixLength) } }

    private fun hotspots(): List<LanSubnet> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && HOTSPOT_NAME.containsMatchIn(it.name) }
            .flatMap { it.interfaceAddresses }
            .mapNotNull { a -> (a.address as? Inet4Address)?.takeIf { it.isSiteLocalAddress }?.let { LanSubnet(it, a.networkPrefixLength.toInt()) } }
    }.getOrDefault(emptyList())

    private companion object {
        const val TAG = "LanNetwork"
        val HOTSPOT_NAME = Regex("^(ap|swlan|softap|wlan)")
    }
}
