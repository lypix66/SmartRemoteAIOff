package com.lypix66.smartremoteai.protocol

import com.lypix66.smartremoteai.diagnostics.NetworkDiagnostics
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey

class ProtocolTest {
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    @Test fun keyInjectWireFormat() {
        // remote_key_inject (field 10) { key_code = 19 (DPAD_UP), direction = SHORT (3) }
        assertEquals("520408131003", hex(RemoteProtocol.key(KeyCode.DPAD_UP, RemoteProtocol.DIRECTION_SHORT)))
    }

    @Test fun pingResponseWireFormat() {
        // remote_ping_response (field 9) { val1 = 300 }
        assertEquals("4a0308ac02", hex(RemoteProtocol.pingResponse(300)))
    }

    @Test fun pairingRequestWireFormat() {
        val msg = ProtoMessage.parse(PairingProtocol.pairingRequest("Test"))
        assertEquals(2, msg.int(1))
        assertEquals(200, msg.int(2))
        val req = msg.message(PairingProtocol.FIELD_PAIRING_REQUEST)!!
        assertEquals("atvremote", req.string(1))
        assertEquals("Test", req.string(2))
    }

    @Test fun optionsUseHexSixSymbolsInputRole() {
        val opts = ProtoMessage.parse(PairingProtocol.options()).message(PairingProtocol.FIELD_OPTIONS)!!
        val enc = opts.message(1)!!
        assertEquals(3, enc.int(1)); assertEquals(6, enc.int(2)); assertEquals(1, opts.int(3))
    }

    @Test fun delimitedRoundTrip() {
        val payload = ByteArray(300) { it.toByte() }
        val out = ByteArrayOutputStream()
        writeDelimited(out, payload)
        assertArrayEquals(payload, readDelimited(ByteArrayInputStream(out.toByteArray())))
    }

    @Test fun imeBatchEditStructure() {
        val m = ProtoMessage.parse(RemoteProtocol.imeText(5, 7, "abc")).message(RemoteProtocol.FIELD_IME_BATCH_EDIT)!!
        assertEquals(5, m.int(1)); assertEquals(7, m.int(2))
        val edit = m.message(3)!!
        assertEquals(1, edit.int(1))
        val obj = edit.message(2)!!
        assertEquals(2, obj.int(1)); assertEquals(2, obj.int(2)); assertEquals("abc", obj.string(3))
    }

    @Test fun pairingSecretAcceptsOnlyMatchingCheckByte() {
        val gen = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val client = gen.generateKeyPair().public as RSAPublicKey
        val server = gen.generateKeyPair().public as RSAPublicKey
        val nonce = byteArrayOf(0x4A, 0x7F)
        val digest = MessageDigest.getInstance("SHA-256").apply {
            update(PairingProtocol.unsigned(client.modulus)); update(PairingProtocol.unsigned(client.publicExponent))
            update(PairingProtocol.unsigned(server.modulus)); update(PairingProtocol.unsigned(server.publicExponent))
            update(nonce)
        }.digest()
        val good = "%02X4A7F".format(digest[0].toInt() and 0xFF)
        val secret = PairingProtocol.computeSecret(good.lowercase(), client, server)
        assertNotNull(secret)
        assertArrayEquals(digest, secret)
        val bad = "%02X4A7F".format((digest[0].toInt() + 1) and 0xFF)
        assertNull(PairingProtocol.computeSecret(bad, client, server))
    }

    @Test fun codeValidation() {
        assertTrue(PairingProtocol.isWellFormedCode("A1B2C3"))
        assertFalse(PairingProtocol.isWellFormedCode("A1B2G3"))
        assertFalse(PairingProtocol.isWellFormedCode("A1B2C"))
        assertEquals("A1B2C3", PairingProtocol.normalizeCode(" a1 b2c3 "))
    }

    @Test fun subnetComparison() {
        val a = InetAddress.getByName("192.168.1.20"); val b = InetAddress.getByName("192.168.1.200"); val c = InetAddress.getByName("192.168.2.5")
        assertTrue(NetworkDiagnostics.sameSubnet(a, b, 24))
        assertFalse(NetworkDiagnostics.sameSubnet(a, c, 24))
        assertTrue(NetworkDiagnostics.sameSubnet(a, c, 16))
    }
}
