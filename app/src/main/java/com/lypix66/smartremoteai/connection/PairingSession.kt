package com.lypix66.smartremoteai.connection

import com.lypix66.smartremoteai.core.RemoteError
import com.lypix66.smartremoteai.core.toRemoteError
import com.lypix66.smartremoteai.protocol.PairingProtocol
import com.lypix66.smartremoteai.protocol.ProtoMessage
import com.lypix66.smartremoteai.protocol.readDelimited
import com.lypix66.smartremoteai.protocol.writeDelimited
import com.lypix66.smartremoteai.security.ClientIdentity
import com.lypix66.smartremoteai.security.TlsConnector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import javax.net.ssl.SSLSocket

/**
 * One pairing attempt on port 6467:
 * [start] makes the TV display a 6-character code, [submit] sends the derived secret.
 */
class PairingSession(
    private val tls: TlsConnector,
    private val identity: ClientIdentity,
    private val clientName: String,
) {
    private var socket: SSLSocket? = null
    val isOpen: Boolean get() = socket != null
    var tvCertificate: X509Certificate? = null
        private set

    suspend fun start(host: String) = withContext(Dispatchers.IO) {
        close()
        try {
            val s = tls.open(host, PairingProtocol.PORT, readTimeoutMs = 15_000)
            socket = s
            tvCertificate = TlsConnector.peerCertificate(s)
            send(PairingProtocol.pairingRequest(clientName))
            while (true) {
                val msg = receive()
                when {
                    msg.has(PairingProtocol.FIELD_PAIRING_REQUEST_ACK) -> send(PairingProtocol.options())
                    msg.has(PairingProtocol.FIELD_OPTIONS) -> send(PairingProtocol.configuration())
                    msg.has(PairingProtocol.FIELD_CONFIGURATION_ACK) -> break // code is now on the TV screen
                    else -> throw RemoteError.Other("Réponse d'appairage inattendue de la TV.")
                }
            }
            s.soTimeout = 0 // the user may take time to read the code
        } catch (e: Exception) {
            close()
            throw e.toRemoteError()
        }
        Unit
    }

    /** Returns the TV certificate once the TV confirms the pairing. */
    suspend fun submit(rawCode: String): X509Certificate = withContext(Dispatchers.IO) {
        val s = socket ?: throw RemoteError.Other("Session d'appairage expirée. Relance l'appairage.")
        val cert = tvCertificate!!
        val code = PairingProtocol.normalizeCode(rawCode)
        if (!PairingProtocol.isWellFormedCode(code)) throw RemoteError.InvalidCode()
        val secret = PairingProtocol.computeSecret(code, identity.publicKey, cert.publicKey as RSAPublicKey)
            ?: throw RemoteError.InvalidCode() // detected locally, the TV keeps waiting: user can retype
        try {
            s.soTimeout = 15_000
            send(PairingProtocol.secret(secret))
            val reply = receive()
            if (!reply.has(PairingProtocol.FIELD_SECRET_ACK)) throw RemoteError.Other("La TV n'a pas confirmé l'appairage.")
            cert
        } catch (e: Exception) {
            throw e.toRemoteError()
        } finally {
            close()
        }
    }

    private fun send(bytes: ByteArray) = writeDelimited(socket!!.outputStream, bytes)

    private fun receive(): ProtoMessage {
        val msg = ProtoMessage.parse(readDelimited(socket!!.inputStream))
        val status = PairingProtocol.status(msg)
        if (status != 0 && status != PairingProtocol.STATUS_OK) {
            throw if (status == 402) RemoteError.InvalidCode() else RemoteError.PairingRejected(status)
        }
        return msg
    }

    fun close() {
        runCatching { socket?.close() }
        socket = null
    }
}
