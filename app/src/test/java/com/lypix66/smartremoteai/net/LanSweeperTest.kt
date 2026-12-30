package com.lypix66.smartremoteai.net

import com.lypix66.smartremoteai.transport.LanHttp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread

class LanSweeperTest {
    private fun ip(s: String) = InetAddress.getByName(s) as Inet4Address

    @Test fun hostsOfAUsualHomeNetwork() {
        val hosts = LanSweeper.hosts(ip("192.168.1.42"), 24)
        assertEquals(253, hosts.size) // 254 usable addresses minus the phone
        assertEquals("192.168.1.1", hosts.first()); assertEquals("192.168.1.254", hosts.last())
        assertFalse("192.168.1.42" in hosts)
    }

    @Test fun hostsOfOtherNetworkSizes() {
        assertEquals(listOf("10.0.0.5"), LanSweeper.hosts(ip("10.0.0.6"), 30))
        val wide = LanSweeper.hosts(ip("192.168.4.10"), 22)
        assertEquals(1021, wide.size); assertTrue("192.168.7.254" in wide)
        // A /16 would be 65 000 addresses: limited to the neighbours of the phone.
        val huge = LanSweeper.hosts(ip("172.16.200.3"), 16)
        assertEquals(253, huge.size); assertTrue(huge.all { it.startsWith("172.16.200.") })
    }

    @Test fun findsTheTvAmongAWholeSubnet() = runBlocking {
        ServerSocket(0, 5, ip("127.0.0.77")).use { tv ->
            val open = ConcurrentLinkedQueue<Pair<String, Int>>()
            val start = System.nanoTime()
            val alive = LanSweeper.sweep(LanSweeper.hosts(ip("127.0.0.1"), 24), listOf(tv.localPort)) { h, p -> open.add(h to p) }
            assertEquals(listOf("127.0.0.77" to tv.localPort), open.toList())
            assertEquals(253, alive.size) // on loopback every address answers, even if only to refuse
            assertTrue((System.nanoTime() - start) / 1_000_000 < 5_000)
        }
    }

    @Test fun silentAddressesDoNotBlockTheSweep() = runBlocking {
        // A server whose backlog is full never answers, like an address without any device.
        val silent = ServerSocket(0, 1, ip("127.0.0.78"))
        val clients = List(8) { thread { runCatching { java.net.Socket().connect(java.net.InetSocketAddress("127.0.0.78", silent.localPort), 3_000) } } }
        Thread.sleep(300)
        val start = System.nanoTime()
        LanSweeper.sweep(listOf("127.0.0.78"), listOf(silent.localPort), timeoutMs = 400) { _, _ -> }
        assertTrue((System.nanoTime() - start) / 1_000_000 in 300..2_000)
        silent.close(); clients.forEach { it.join() }
    }
}

/** A TV that answers correctly but never closes the connection. */
class LanHttpTest {
    private fun serve(response: String, block: (Int) -> Unit) {
        val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val t = thread(isDaemon = true) {
            runCatching {
                val s = server.accept()
                s.getInputStream().read(ByteArray(2048))
                s.getOutputStream().apply { write(response.toByteArray()); flush() }
                Thread.sleep(5_000)
            }
        }
        try { block(server.localPort) } finally { server.close(); t.interrupt() }
    }

    @Test fun stopsAtContentLength() = serve("HTTP/1.1 200 OK\r\ncontent-length: 7\r\n\r\ntélé !") { port ->
        val start = System.nanoTime()
        val r = LanHttp.request("127.0.0.1", port, "GET", "/", timeoutMs = 1_500)
        assertEquals(200, r.code); assertTrue(r.body.startsWith("tél"))
        assertTrue("must not wait for the timeout", (System.nanoTime() - start) / 1_000_000 < 1_000)
    }

    @Test fun keepsTheAnswerWhenTheLengthIsUnknown() = serve("HTTP/1.1 200 OK\r\nServer: x\r\n\r\n<name>FireTVRemote</name>") { port ->
        val r = LanHttp.request("127.0.0.1", port, "GET", "/", timeoutMs = 500)
        assertEquals(200, r.code); assertTrue("FireTVRemote" in r.body)
    }
}
