package com.lypix66.smartremoteai.discovery

import com.lypix66.smartremoteai.core.RemoteError
import com.lypix66.smartremoteai.core.toRemoteError
import com.lypix66.smartremoteai.transport.FireTvApi
import com.lypix66.smartremoteai.transport.Protocol
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import kotlin.concurrent.thread

class ProbeTest {
    private fun option(p: Protocol) = ProtocolOption(p, "x")

    @Test fun retriesOnlyWhenTheVerdictIsDoubtful() {
        val timeout = SocketTimeoutException("timed out"); val refused = java.net.ConnectException("Connection refused")
        assertTrue(DiscoveryRepository.shouldRetry(emptyList(), timeout))
        assertTrue(DiscoveryRepository.shouldRetry(emptyList(), refused))
        assertTrue(DiscoveryRepository.shouldRetry(listOf(option(Protocol.ADB)), timeout))
        assertFalse(DiscoveryRepository.shouldRetry(listOf(option(Protocol.ROKU)), refused))
        assertFalse(DiscoveryRepository.shouldRetry(listOf(option(Protocol.FIRE_TV)), timeout))
        assertFalse(DiscoveryRepository.shouldRetry(listOf(option(Protocol.ANDROID_TV)), null))
    }

    /** Whole Fire TV check against a fake TV that keeps its sockets open. */
    @Test fun recognisesAFireTvThatKeepsTheConnectionOpen() = runBlocking {
        val body = "<service><name>FireTVRemote</name></service>"
        ServerSocket(FireTvApi.DIAL_PORT, 5, InetAddress.getByName("127.0.0.79")).use { server ->
            thread(isDaemon = true) {
                runCatching {
                    val s = server.accept()
                    s.getInputStream().read(ByteArray(2048))
                    s.getOutputStream().apply { write("HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray()); flush() }
                    Thread.sleep(6_000)
                }
            }
            assertTrue(FireTvApi.isFireTv("127.0.0.79"))
        }
    }

    @Test fun onlyAnExplicitAlertMeansNotPaired() {
        fun map(t: Throwable) = t.toRemoteError(commandPort = true)
        assertTrue(map(SSLException("Read error: SSLV3_ALERT_CERTIFICATE_UNKNOWN")) is RemoteError.NotPaired)
        assertTrue(map(SSLHandshakeException("connection closed")) is RemoteError.HandshakeDropped)
        assertTrue(map(EOFException()) is RemoteError.HandshakeDropped)
        assertTrue(map(SocketException("Connection reset")) is RemoteError.HandshakeDropped)
        assertTrue(map(SocketTimeoutException("Read timed out")) is RemoteError.Timeout)
        assertFalse(RemoteError.HandshakeDropped().fatal)
    }
}
