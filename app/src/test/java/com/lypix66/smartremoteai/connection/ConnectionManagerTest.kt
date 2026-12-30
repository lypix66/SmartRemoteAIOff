package com.lypix66.smartremoteai.connection

import android.content.ContextWrapper
import android.content.SharedPreferences
import com.lypix66.smartremoteai.core.RemoteError
import com.lypix66.smartremoteai.data.SettingsRepository
import com.lypix66.smartremoteai.devices.DeviceRepository
import com.lypix66.smartremoteai.devices.SavedTv
import com.lypix66.smartremoteai.protocol.KeyCode
import com.lypix66.smartremoteai.security.ClientIdentity
import com.lypix66.smartremoteai.security.TlsConnector
import com.lypix66.smartremoteai.transport.Protocol
import com.lypix66.smartremoteai.transport.Transport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList

class ConnectionManagerTest {
    private class FakePrefs { val map = HashMap<String, Any?>()
        private val editor: SharedPreferences.Editor by lazy { proxy { name, args -> if (name.startsWith("put")) map[args[0] as String] = args[1]; if (name == "commit") true else if (name == "apply") null else editor } }
        val prefs: SharedPreferences = proxy { name, args -> when { name == "edit" -> editor; name.startsWith("get") -> map[args[0]] ?: args[1]; else -> null } }
        private inline fun <reified T> proxy(crossinline f: (String, Array<Any?>) -> Any?): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, m, a -> f(m.name, a ?: emptyArray()) } as T
    }

    private class FakeContext : ContextWrapper(null) {
        private val files = HashMap<String, FakePrefs>()
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = files.getOrPut(name) { FakePrefs() }.prefs
    }

    private class FakeLan : LanLink {
        val up = MutableStateFlow(true)
        @Volatile var newAddress: String? = null
        override fun isUp() = up.value
        override suspend fun awaitUp() { up.first { it } }
        override suspend fun locate(tv: SavedTv) = newAddress
    }

    /** [script] is run by open(); the link then holds until [lost] is completed. */
    private class FakeTransport(val host: String, val script: suspend () -> Unit) : Transport {
        val lost = CompletableDeferred<Unit>()
        val keys = CopyOnWriteArrayList<Int>()
        @Volatile var closed = false
        override val features = Transport.BASIC
        override suspend fun open(hint: (String) -> Unit) = script()
        override suspend fun monitor() { lost.await(); throw RemoteError.Disconnected() }
        override suspend fun key(code: Int) { if (closed) throw RemoteError.NotConnected(); keys.add(code) }
        override fun close() { closed = true }
    }

    private val context = FakeContext()
    private val devices = DeviceRepository(context)
    private val lan = FakeLan()
    private val opened = CopyOnWriteArrayList<FakeTransport>()
    @Volatile private var script: suspend (host: String, n: Int) -> Unit = { _, _ -> }
    private val manager = ConnectionManager(TlsConnector(ClientIdentity()), devices, SettingsRepository(context), "test", lan,
        RetryPolicy(maxAttempts = 6, baseDelayMs = 20, maxDelayMs = 40, stableMs = 0)) { tv ->
        val n = opened.size
        FakeTransport(tv.host) { script(tv.host, n) }.also { opened.add(it) }
    }

    private fun tv(id: String = "roku:1", host: String = "192.168.1.20") =
        SavedTv(id = id, name = id, host = host, pairingCert = "", protocol = Protocol.ROKU).also { devices.upsert(it) }

    private suspend inline fun <reified S : ConnectionState> await(crossinline ok: (S) -> Boolean = { true }): S =
        withTimeout(5_000) { manager.state.first { it is S && ok(it) } as S }

    @After fun tearDown() = manager.disconnect()

    @Test fun followsATvWhoseAddressChanged() = runBlocking {
        lan.newAddress = "192.168.1.35"
        script = { host, _ -> if (host != "192.168.1.35") throw RemoteError.Timeout() }
        manager.connect(tv())
        assertEquals("192.168.1.35", await<ConnectionState.Connected>().tv.host)
        assertEquals("the new address is remembered", "192.168.1.35", devices.get("roku:1")!!.host)
    }

    @Test fun manyShortCutsOverTimeNeverEndInFailure() = runBlocking {
        manager.connect(tv())
        repeat(10) { i -> // more cuts than maxAttempts
            withTimeout(5_000) { while (opened.size <= i || manager.state.value !is ConnectionState.Connected) delay(5) }
            opened[i].lost.complete(Unit)
            withTimeout(5_000) { while (opened.size <= i + 1) { assertFalse(manager.state.value is ConnectionState.Failed); delay(5) } }
        }
        await<ConnectionState.Connected>(); Unit
    }

    @Test fun givesUpOnATvThatNeverAnswers() = runBlocking {
        script = { _, _ -> throw RemoteError.Timeout() }
        manager.connect(tv())
        assertTrue(await<ConnectionState.Failed>().error is RemoteError.Timeout)
        assertEquals(6, opened.size)
    }

    /** The first connection is stuck in a blocking call when the user picks another TV. */
    @Test fun aLingeringSessionDoesNotBreakTheNewOne() = runBlocking {
        script = { _, n -> if (n == 0) { Thread.sleep(400); throw RemoteError.Timeout() } }
        manager.connect(tv("roku:1", "192.168.1.20"))
        withTimeout(2_000) { while (opened.isEmpty()) delay(5) }
        delay(50)
        manager.connect(tv("roku:2", "192.168.1.21"))
        await<ConnectionState.Connected> { it.tv.id == "roku:2" }
        delay(700) // the old call ends here
        assertEquals("roku:2", (manager.state.value as ConnectionState.Connected).tv.id)
        assertFalse(opened[1].closed)
        manager.sendKey(KeyCode.HOME)
        assertEquals(listOf(KeyCode.HOME), opened[1].keys.toList())
    }

    @Test fun nothingIsReportedAfterAPause() = runBlocking {
        script = { _, _ -> Thread.sleep(200); throw RemoteError.Timeout() }
        manager.connect(tv())
        withTimeout(2_000) { while (opened.isEmpty()) delay(5) }
        manager.pause()
        delay(500)
        assertEquals(ConnectionState.Idle, manager.state.value)
    }

    @Test fun aTvThatHangsUpWhileStartingIsNotUnpaired() = runBlocking {
        script = { _, n -> if (n < 2) throw RemoteError.HandshakeDropped() }
        manager.connect(tv())
        await<ConnectionState.Connected>(); Unit
    }

    @Test fun aTvThatKeepsHangingUpNeedsPairing() = runBlocking {
        script = { _, _ -> throw RemoteError.HandshakeDropped() }
        manager.connect(tv())
        assertTrue(await<ConnectionState.Failed>().error is RemoteError.NotPaired)
        assertEquals(3, opened.size)
    }

    @Test fun waitsForTheWifiInsteadOfBurningAttempts() = runBlocking {
        lan.up.value = false
        manager.connect(tv())
        await<ConnectionState.Connecting> { it.lastError is RemoteError.NoWifi }
        delay(300)
        assertTrue(opened.isEmpty())
        lan.up.value = true
        await<ConnectionState.Connected>(); Unit
    }

    @Test fun reconnectsByItselfWhenTheWifiComesBackAfterAFailure() = runBlocking {
        script = { _, _ -> throw RemoteError.Timeout() }
        manager.connect(tv())
        await<ConnectionState.Failed>()
        script = { _, _ -> }
        manager.onNetworkAvailable()
        await<ConnectionState.Connected>(); Unit
    }
}
