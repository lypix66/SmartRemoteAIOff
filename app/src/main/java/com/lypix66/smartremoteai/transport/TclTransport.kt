package com.lypix66.smartremoteai.transport

import com.lypix66.smartremoteai.core.RemoteError
import com.lypix66.smartremoteai.core.toRemoteError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

/**
 * TCL "nScreen" protocol used by non-Android TCL smart TVs (TCP 4123, XML key events).
 * EXPERIMENTAL: reverse-engineered by the community, behaviour varies with firmware.
 */
class TclTransport(private val host: String) : Transport {
    override val features = Transport.BASIC
    private var socket: Socket? = null
    private val lock = Mutex()

    override suspend fun open(hint: (String) -> Unit) {
        val s = withContext(Dispatchers.IO) {
            try { Socket().apply { connect(InetSocketAddress(host, PORT), 4_000); tcpNoDelay = true } } catch (e: Exception) { throw e.toRemoteError() }
        }
        socket = s
    }

    override suspend fun monitor() {
        // The TV never closes an idle socket; reconnect periodically to detect a powered-off TV.
        while (true) {
            delay(15_000)
            withContext(Dispatchers.IO) {
                try { Socket().use { it.connect(InetSocketAddress(host, PORT), 3_000) } } catch (e: Exception) { throw RemoteError.Disconnected() }
            }
        }
    }

    override suspend fun key(code: Int) {
        val name = KeyMaps.tcl(code) ?: throw RemoteError.Unsupported("Cette touche")
        val xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?><root><action name=\"setKey\" eventAction=\"TR_DOWN\" keyCode=\"$name\" /></root>"
        lock.withLock {
            withContext(Dispatchers.IO) {
                val s = socket ?: throw RemoteError.NotConnected()
                try { s.getOutputStream().apply { write(xml.toByteArray()); flush() } } catch (e: Exception) { throw RemoteError.Disconnected() }
            }
        }
    }

    override fun close() { runCatching { socket?.close() }; socket = null }

    companion object { const val PORT = 4123 }
}
