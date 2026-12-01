package com.lypix66.smartremoteai.transport

import com.lypix66.smartremoteai.protocol.KeyCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey

class TransportTest {
    @Test fun adbMessageRoundTrip() {
        val payload = "host::x\u0000".toByteArray()
        val bytes = Adb.encode(Adb.CNXN, Adb.VERSION, Adb.MAX_PAYLOAD, payload)
        assertEquals(24 + payload.size, bytes.size)
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(Adb.CNXN, header.getInt(0))
        assertEquals(payload.sumOf { it.toInt() and 0xFF }, header.getInt(16))
        assertEquals(Adb.CNXN xor -1, header.getInt(20))
        val m = Adb.read(DataInputStream(ByteArrayInputStream(bytes)))
        assertEquals(Adb.CNXN, m.command); assertEquals(Adb.VERSION, m.arg0); assertEquals("host::x\u0000", String(m.data))
    }

    @Test fun adbPublicKeyFormat() {
        val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().public as RSAPublicKey
        val text = String(Adb.publicKey(key, "test"))
        assertTrue(text.endsWith(" test\u0000"))
        val raw = java.util.Base64.getDecoder().decode(text.substringBefore(' '))
        assertEquals(524, raw.size)
        val b = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(64, b.getInt(0))
        // n0inv * n[0] == -1 mod 2^32
        val n0 = BigInteger.valueOf(b.getInt(8).toLong() and 0xFFFFFFFFL)
        val n0inv = BigInteger.valueOf(b.getInt(4).toLong() and 0xFFFFFFFFL)
        assertEquals(BigInteger.ONE.shiftLeft(32).subtract(BigInteger.ONE), n0.multiply(n0inv).mod(BigInteger.ONE.shiftLeft(32)))
        assertEquals(65537, b.getInt(520))
    }

    @Test fun shellQuoting() {
        assertEquals("'it'\\''s'", Adb.shellQuote("it's"))
    }

    @Test fun keyMaps() {
        assertEquals("Select", KeyMaps.roku(KeyCode.DPAD_CENTER))
        assertEquals("TR_KEY_OK", KeyMaps.tcl(KeyCode.DPAD_CENTER))
        assertEquals(-0x224, KeyMaps.hid(KeyCode.BACK))
        assertEquals(0x04 to false, KeyMaps.hidChar('a'))
        assertEquals(0x04 to true, KeyMaps.hidChar('A'))
        assertEquals(0x1E to true, KeyMaps.hidChar('!'))
        assertEquals(0x38 to true, KeyMaps.hidChar('?'))
        assertNull(KeyMaps.hidChar('é'))
        assertEquals("837", KeyMaps.rokuChannel(AppShortcut.of("https://www.youtube.com")!!))
    }
}

class FireTvTest {
    @Test fun actionNames() {
        assertEquals("dpad_up", FireTvApi.action(KeyCode.DPAD_UP))
        assertEquals("select", FireTvApi.action(KeyCode.DPAD_CENTER))
        assertEquals("home", FireTvApi.action(KeyCode.HOME))
        assertEquals("volume_down", FireTvApi.action(KeyCode.VOLUME_DOWN))
        assertNull(FireTvApi.action(KeyCode.SEARCH))
        assertEquals("com.netflix.ninja", FireTvApi.appPackage("netflix"))
        assertTrue(Protocol.FIRE_TV.needsPairing)
    }
}
