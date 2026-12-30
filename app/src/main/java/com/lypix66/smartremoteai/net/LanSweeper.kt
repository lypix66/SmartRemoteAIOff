package com.lypix66.smartremoteai.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel

/**
 * Finds hosts by simply trying to open TCP ports on every address of the subnet.
 * Needs no multicast at all: many routers drop mDNS/SSDP between Wi-Fi bands, mesh nodes or repeaters.
 */
object LanSweeper {
    /** Hosts to try for a phone at [address]/[prefix]. Very large networks are reduced to the /24 around the phone. */
    fun hosts(address: Inet4Address, prefix: Int): List<String> {
        val bits = if (prefix in 22..30) prefix else 24
        val ip = address.address.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xFF) }
        val size = 1 shl (32 - bits)
        val network = ip and (size - 1).inv()
        return (1 until size - 1).map { network + it }.filter { it != ip }.map { v ->
            "${v ushr 24 and 0xFF}.${v ushr 16 and 0xFF}.${v ushr 8 and 0xFF}.${v and 0xFF}"
        }
    }

    private class Attempt(val host: String, val port: Int, val channel: SocketChannel, val deadline: Long)

    /**
     * Calls [onOpen] as soon as a port accepts the connection. Returns the hosts that are alive, i.e. that accepted
     * or actively refused at least one connection.
     * [timeoutMs] is above 1 s so that a TV in Wi-Fi power saving gets a second SYN (sent by the kernel after 1 s).
     */
    suspend fun sweep(hosts: List<String>, ports: List<Int>, timeoutMs: Long = 1_500, onOpen: (host: String, port: Int) -> Unit): Set<String> = withContext(Dispatchers.IO) {
        val queue = ArrayDeque<Pair<String, Int>>()
        hosts.forEach { h -> ports.forEach { p -> queue.add(h to p) } }
        val alive = LinkedHashSet<String>()
        val pending = HashMap<SelectionKey, Attempt>()
        Selector.open().use { selector ->
            try {
                while (queue.isNotEmpty() || pending.isNotEmpty()) {
                    ensureActive()
                    var budget = BURST // spread the ARP broadcasts: access points drop large bursts
                    while (queue.isNotEmpty() && pending.size < MAX_IN_FLIGHT && budget-- > 0) {
                        val (host, port) = queue.removeFirst()
                        val channel = try { SocketChannel.open() } catch (e: Exception) {
                            if (pending.isEmpty()) return@withContext alive // no socket available at all
                            queue.addFirst(host to port); break
                        }
                        try {
                            channel.configureBlocking(false)
                            if (channel.connect(InetSocketAddress(InetAddress.getByName(host), port))) {
                                channel.close(); alive += host; onOpen(host, port)
                            } else {
                                val key = channel.register(selector, SelectionKey.OP_CONNECT)
                                pending[key] = Attempt(host, port, channel, System.nanoTime() + timeoutMs * 1_000_000)
                            }
                        } catch (e: Exception) {
                            runCatching { channel.close() }
                            if (e.isRefusal()) alive += host
                        }
                    }
                    selector.select(SELECT_MS)
                    selector.selectedKeys().forEach { key ->
                        val a = pending.remove(key) ?: return@forEach
                        val open = try { a.channel.finishConnect() } catch (e: Exception) { if (e.isRefusal()) alive += a.host; false }
                        runCatching { a.channel.close() }
                        if (open) { alive += a.host; onOpen(a.host, a.port) }
                    }
                    selector.selectedKeys().clear()
                    val now = System.nanoTime()
                    val expired = pending.entries.iterator()
                    while (expired.hasNext()) {
                        val a = expired.next().value
                        if (a.deadline - now < 0) { expired.remove(); runCatching { a.channel.close() } }
                    }
                }
            } finally {
                pending.values.forEach { a -> runCatching { a.channel.close() } }
            }
        }
        alive
    }

    private fun Exception.isRefusal() = this is ConnectException && message.orEmpty().contains("refused", true)

    private const val MAX_IN_FLIGHT = 400
    private const val BURST = 48
    private const val SELECT_MS = 25L
}
