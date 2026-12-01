package com.lypix66.smartremoteai.protocol

import java.math.BigInteger
import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey

/**
 * Android TV Remote v2 pairing messages (port 6467). See polo.proto in
 * android.googlesource.com/platform/external/google-tv-pairing-protocol.
 */
object PairingProtocol {
    const val PORT = 6467
    const val STATUS_OK = 200
    private const val PROTOCOL_VERSION = 2

    const val FIELD_PAIRING_REQUEST = 10
    const val FIELD_PAIRING_REQUEST_ACK = 11
    const val FIELD_OPTIONS = 20
    const val FIELD_CONFIGURATION = 30
    const val FIELD_CONFIGURATION_ACK = 31
    const val FIELD_SECRET = 40
    const val FIELD_SECRET_ACK = 41

    private const val ENCODING_HEXADECIMAL = 3
    private const val SYMBOL_LENGTH = 6
    private const val ROLE_INPUT = 1

    private fun outer(field: Int, payload: ByteArray): ByteArray =
        ProtoWriter().int(1, PROTOCOL_VERSION).int(2, STATUS_OK).bytes(field, payload).toByteArray()

    fun pairingRequest(clientName: String): ByteArray =
        outer(FIELD_PAIRING_REQUEST, ProtoWriter().string(1, "atvremote").string(2, clientName).toByteArray())

    fun options(): ByteArray = outer(
        FIELD_OPTIONS,
        ProtoWriter()
            .message(1) { int(1, ENCODING_HEXADECIMAL); int(2, SYMBOL_LENGTH) }
            .int(3, ROLE_INPUT)
            .toByteArray(),
    )

    fun configuration(): ByteArray = outer(
        FIELD_CONFIGURATION,
        ProtoWriter()
            .message(1) { int(1, ENCODING_HEXADECIMAL); int(2, SYMBOL_LENGTH) }
            .int(2, ROLE_INPUT)
            .toByteArray(),
    )

    fun secret(secret: ByteArray): ByteArray = outer(FIELD_SECRET, ProtoWriter().bytes(1, secret).toByteArray())

    /** Status code of an incoming pairing OuterMessage (200 = OK). */
    fun status(message: ProtoMessage): Int = message.int(2)

    fun normalizeCode(raw: String): String = raw.filter { !it.isWhitespace() }.uppercase()

    fun isWellFormedCode(code: String): Boolean = code.length == SYMBOL_LENGTH && code.all { it in "0123456789ABCDEF" }

    /**
     * secret = SHA-256(client modulus, client exponent, server modulus, server exponent, code[2..5]).
     * The first byte of the hash must equal code[0..1]: this lets us reject a mistyped code locally.
     * Returns null when the code does not match the check byte.
     */
    fun computeSecret(code: String, client: RSAPublicKey, server: RSAPublicKey): ByteArray? {
        val normalized = normalizeCode(code)
        require(isWellFormedCode(normalized)) { "Le code doit contenir 6 caractères (0-9, A-F)." }
        val codeBytes = ByteArray(3) { i -> normalized.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        val digest = MessageDigest.getInstance("SHA-256").apply {
            update(unsigned(client.modulus)); update(unsigned(client.publicExponent))
            update(unsigned(server.modulus)); update(unsigned(server.publicExponent))
            update(codeBytes, 1, 2)
        }.digest()
        return if (digest[0] == codeBytes[0]) digest else null
    }

    fun unsigned(value: BigInteger): ByteArray {
        val raw = value.toByteArray()
        return if (raw.size > 1 && raw[0] == 0.toByte()) raw.copyOfRange(1, raw.size) else raw
    }
}
