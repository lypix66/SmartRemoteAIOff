package com.lypix66.smartremoteai.discovery

import com.lypix66.smartremoteai.security.ClientIdentity
import com.lypix66.smartremoteai.security.TlsConnector
import com.lypix66.smartremoteai.transport.FireTvApi
import com.lypix66.smartremoteai.transport.Protocol
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyStore
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlin.concurrent.thread

/** Fire TVs that do not behave like the textbook one, simulated on loopback addresses. */
class FireTvDetectionTest {
    private val servers = CopyOnWriteArrayList<ServerSocket>()
    private val tls = TlsConnector(ClientIdentity())
    private val dialBody = "<service><name>FireTVRemote</name></service>"

    @After fun tearDown() = servers.forEach { it.close() }

    private fun serve(server: ServerSocket, answer: (Socket, String) -> Unit) {
        servers += server
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching {
                val s = server.accept()
                thread(isDaemon = true) { runCatching { val b = ByteArray(4096); val n = s.getInputStream().read(b); if (n > 0) answer(s, String(b, 0, n)); s.close() } }
            }
        }
    }

    private fun dial(host: String, answer: (Socket, String) -> Unit) = serve(ServerSocket(FireTvApi.DIAL_PORT, 50, InetAddress.getByName(host)), answer)

    private fun commandApi(host: String, code: Int = 403) = serve(sslContext.serverSocketFactory.createServerSocket(FireTvApi.PORT, 50, InetAddress.getByName(host))) { s, _ ->
        val body = """{"description":"Invalid token"}"""
        s.getOutputStream().apply { write("HTTP/1.1 $code X\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray()); flush() }
    }

    private fun Socket.reply(text: String) = getOutputStream().apply { write(text.toByteArray()); flush() }

    private fun isDetected(host: String) = runBlocking { DiscoveryRepository.probeAll(tls, host).first.any { it.protocol == Protocol.FIRE_TV } }

    @Test fun textbook() { dial("127.0.1.1") { s, _ -> s.reply("HTTP/1.1 200 OK\r\nContent-Length: ${dialBody.length}\r\n\r\n$dialBody") }; assertTrue(isDetected("127.0.1.1")) }

    @Test fun chunked() { dial("127.0.1.2") { s, _ -> s.reply("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n2c\r\n$dialBody\r\n0\r\n\r\n") }; assertTrue(isDetected("127.0.1.2")) }

    /** The TV closes abruptly (RST) right after its answer. */
    @Test fun resetAfterTheAnswer() { dial("127.0.1.3") { s, _ -> s.reply("HTTP/1.1 200 OK\r\n\r\n$dialBody"); Thread.sleep(100); s.setSoLinger(true, 0) }; assertTrue(isDetected("127.0.1.3")) }

    /** DIAL is silent or refuses, yet the command API works: a saved TV connects, so it must be detected too. */
    @Test fun onlyTheCommandApiAnswers() { commandApi("127.0.1.4"); assertTrue(isDetected("127.0.1.4")) }

    @Test fun dialKnowsNoAppButTheCommandApiAnswers() {
        dial("127.0.1.5") { s, _ -> s.reply("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n") }
        commandApi("127.0.1.5"); assertTrue(isDetected("127.0.1.5"))
    }

    @Test fun anOrdinaryWebServerIsNotATv() { commandApi("127.0.1.6", code = 404); assertFalse(isDetected("127.0.1.6")) }

    @Test fun theMessageTellsAbsentFromIncompatible() {
        val absent = DiscoveryRepository.noProtocolMessage(java.net.NoRouteToHostException("EHOSTUNREACH"), false)
        assertTrue(absent.startsWith("Rien ne répond"))
        assertTrue(DiscoveryRepository.noProtocolMessage(java.net.SocketTimeoutException(), true).startsWith("Rien ne répond"))
        assertTrue(DiscoveryRepository.noProtocolMessage(java.net.ConnectException("Connection refused"), false).startsWith("Un appareil répond"))
    }

    companion object {
        private val sslContext: SSLContext by lazy {
            val f = File.createTempFile("firetv", ".p12").apply { delete(); deleteOnExit() }
            val p = ProcessBuilder(System.getProperty("java.home") + "/bin/keytool", "-genkeypair", "-alias", "tv", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=FakeFireTv",
                "-validity", "2", "-storetype", "PKCS12", "-keystore", f.path, "-storepass", "password").redirectErrorStream(true).start()
            p.inputStream.readBytes(); check(p.waitFor() == 0)
            val ks = KeyStore.getInstance("PKCS12").apply { f.inputStream().use { load(it, "password".toCharArray()) } }
            val km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, "password".toCharArray()) }
            SSLContext.getInstance("TLS").apply { init(km.keyManagers, null, null) }
        }
    }
}
