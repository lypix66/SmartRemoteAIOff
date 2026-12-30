package com.lypix66.smartremoteai.transport

import com.lypix66.smartremoteai.core.RemoteError
import com.lypix66.smartremoteai.core.toRemoteError
import com.lypix66.smartremoteai.protocol.RemoteProtocol
import com.lypix66.smartremoteai.security.ClientIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.EOFException
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.interfaces.RSAPublicKey

/** ADB wire protocol (legacy TCP transport, port 5555). */
object Adb {
    const val CNXN = 0x4e584e43
    const val AUTH = 0x48545541
    const val OPEN = 0x4e45504f
    const val OKAY = 0x59414b4f
    const val CLSE = 0x45534c43
    const val WRTE = 0x45545257
    const val VERSION = 0x01000000
    const val MAX_PAYLOAD = 4096
    const val AUTH_TOKEN = 1
    const val AUTH_SIGNATURE = 2
    const val AUTH_RSAPUBLICKEY = 3

    /** DER prefix of a SHA-1 DigestInfo: adbd verifies RSA_sign(NID_sha1, token). */
    val SHA1_DIGEST_INFO = byteArrayOf(0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14)

    class Message(val command: Int, val arg0: Int, val arg1: Int, val data: ByteArray)

    fun encode(command: Int, arg0: Int, arg1: Int, data: ByteArray = ByteArray(0)): ByteArray {
        val checksum = data.fold(0) { acc, b -> acc + (b.toInt() and 0xFF) }
        return ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(command).putInt(arg0).putInt(arg1).putInt(data.size).putInt(checksum).putInt(command.inv())
            .put(data).array()
    }

    fun read(input: DataInputStream): Message {
        val header = ByteArray(24)
        input.readFully(header)
        val b = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val command = b.int; val arg0 = b.int; val arg1 = b.int; val length = b.int
        if (length < 0 || length > 1_048_576) throw EOFException("ADB: taille invalide")
        val data = ByteArray(length)
        input.readFully(data)
        return Message(command, arg0, arg1, data)
    }

    /** Android's RSAPublicKey struct (mincrypt format), base64 + " name\0", as adbd expects. */
    fun publicKey(key: RSAPublicKey, name: String): ByteArray {
        val words = 64
        val n = key.modulus
        val r32 = BigInteger.ONE.shiftLeft(32)
        val n0inv = n.mod(r32).modInverse(r32).negate().mod(r32)
        val rr = BigInteger.ONE.shiftLeft(4096).mod(n)
        val buf = ByteBuffer.allocate(4 + 4 + words * 4 * 2 + 4).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(words).putInt(n0inv.toInt())
        putLittleEndianWords(buf, n, words)
        putLittleEndianWords(buf, rr, words)
        buf.putInt(key.publicExponent.toInt())
        val b64 = java.util.Base64.getEncoder().encodeToString(buf.array())
        return "$b64 $name\u0000".toByteArray()
    }

    private fun putLittleEndianWords(buf: ByteBuffer, value: BigInteger, words: Int) {
        val mask = BigInteger.ONE.shiftLeft(32).subtract(BigInteger.ONE)
        var v = value
        repeat(words) { buf.putInt(v.and(mask).toInt()); v = v.shiftRight(32) }
    }

    /** Quotes a string for `sh -c`. */
    fun shellQuote(s: String) = "'" + s.replace("'", "'\\''") + "'"
}

/**
 * Remote control through ADB network debugging: works on Android TV (incl. older TCL) and Fire TV
 * once "ADB debugging / network debugging" is enabled. The TV asks the user to authorise the phone once.
 */
class AdbTransport(private val host: String, private val identity: ClientIdentity, private val port: Int = PORT) : Transport {
    override val features = Transport.BASIC or RemoteProtocol.FEATURE_IME or RemoteProtocol.FEATURE_APP_LINK
    private var socket: Socket? = null
    private var input: DataInputStream? = null
    private var output: OutputStream? = null
    private val lock = Mutex()
    private var nextLocalId = 1
    private val keys = Channel<Int>(capacity = 4, onBufferOverflow = BufferOverflow.DROP_LATEST)

    override suspend fun open(hint: (String) -> Unit) = withContext(Dispatchers.IO) {
        val s = try {
            Socket().apply { connect(InetSocketAddress(host, port), 4_000); tcpNoDelay = true; soTimeout = 6_000 }
        } catch (e: Exception) { throw e.toRemoteError() }
        socket = s
        val inp = DataInputStream(s.getInputStream().buffered()); input = inp
        val out = s.getOutputStream(); output = out
        var sentKey = false
        try {
            send(Adb.CNXN, Adb.VERSION, Adb.MAX_PAYLOAD, "host::SmartRemoteAI\u0000".toByteArray())
            var sentSignature = false
            while (true) {
                val m = Adb.read(inp)
                when (m.command) {
                    Adb.CNXN -> break
                    Adb.AUTH -> if (!sentSignature) {
                        sentSignature = true
                        send(Adb.AUTH, Adb.AUTH_SIGNATURE, 0, identity.signPkcs1Raw(Adb.SHA1_DIGEST_INFO + m.data))
                    } else if (!sentKey) {
                        sentKey = true
                        send(Adb.AUTH, Adb.AUTH_RSAPUBLICKEY, 0, Adb.publicKey(identity.publicKey, "SmartRemoteAI@${android.os.Build.MODEL}"))
                        hint("Sur la TV, accepte « Autoriser le débogage » et coche « Toujours autoriser depuis cet ordinateur ».")
                        s.soTimeout = 90_000
                    } else throw RemoteError.Rejected("La TV a refusé l'autorisation ADB.")
                }
            }
            s.soTimeout = 8_000
        } catch (e: SocketTimeoutException) {
            close()
            if (!sentKey) throw RemoteError.Timeout() // the TV was just slow: no authorisation was ever asked
            throw RemoteError.Rejected("Autorisation non validée sur la TV. Réessaie et accepte la demande affichée sur la TV.")
        } catch (e: RemoteError) {
            close(); throw e
        } catch (e: Exception) {
            close(); throw e.toRemoteError()
        }
        Unit
    }

    override suspend fun monitor() = coroutineScope {
        launch { for (code in keys) exec("input keyevent $code") }
        while (true) {
            delay(15_000)
            exec("echo 1")
        }
    }

    override suspend fun key(code: Int) {
        keys.trySend(code)
    }

    override suspend fun text(value: String) {
        val escaped = value.replace(" ", "%s")
        exec("input text ${Adb.shellQuote(escaped)}")
    }

    override suspend fun link(url: String) {
        exec("am start -a android.intent.action.VIEW -d ${Adb.shellQuote(url)}")
    }

    /** Runs a shell command on its own ADB stream and waits for it to finish. */
    private suspend fun exec(command: String) = lock.withLock {
        withContext(Dispatchers.IO) {
            val inp = input ?: throw RemoteError.NotConnected()
            try {
                val local = nextLocalId++
                send(Adb.OPEN, local, 0, "shell:$command\u0000".toByteArray())
                while (true) {
                    val m = Adb.read(inp)
                    if (m.arg1 != local) continue
                    when (m.command) {
                        Adb.WRTE -> send(Adb.OKAY, local, m.arg0)
                        Adb.CLSE -> { send(Adb.CLSE, local, m.arg0); break }
                    }
                }
            } catch (e: Exception) {
                throw RemoteError.Disconnected()
            }
        }
    }

    private fun send(command: Int, arg0: Int, arg1: Int, data: ByteArray = ByteArray(0)) {
        val out = output ?: throw RemoteError.NotConnected()
        out.write(Adb.encode(command, arg0, arg1, data)); out.flush()
    }

    override fun close() {
        keys.close()
        runCatching { socket?.close() }
        socket = null; input = null; output = null
    }

    companion object {
        const val PORT = 5555

        /** True if an ADB daemon answers the CNXN handshake (does not trigger any prompt on the TV). */
        suspend fun probe(host: String, port: Int = PORT): Boolean = withContext(Dispatchers.IO) {
            runCatching {
                Socket().use { s ->
                    s.connect(InetSocketAddress(host, port), 2_500); s.soTimeout = 3_000
                    s.getOutputStream().write(Adb.encode(Adb.CNXN, Adb.VERSION, Adb.MAX_PAYLOAD, "host::probe\u0000".toByteArray()))
                    val m = Adb.read(DataInputStream(s.getInputStream()))
                    m.command == Adb.AUTH || m.command == Adb.CNXN
                }
            }.getOrDefault(false)
        }
    }
}
