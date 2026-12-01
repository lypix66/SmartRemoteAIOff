package com.lypix66.smartremoteai.security

import android.util.Base64
import java.io.ByteArrayInputStream
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * Opens mutually-authenticated TLS sockets to the TV.
 * TV certificates are self-signed: the first one is accepted only during PIN pairing,
 * afterwards the connection is pinned to the stored fingerprint.
 */
class TlsConnector(private val identity: ClientIdentity) {

    /** [expectedFingerprint] null = accept any certificate (pairing / probing only). */
    fun open(host: String, port: Int, readTimeoutMs: Int, expectedFingerprint: String? = null, connectTimeoutMs: Int = 5_000): SSLSocket {
        val trust = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val leaf = chain?.firstOrNull() ?: throw CertificateException("Aucun certificat TV")
                if (expectedFingerprint != null && fingerprint(leaf) != expectedFingerprint) throw CertificateMismatch()
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val context = SSLContext.getInstance("TLS").apply { init(arrayOf(identity.keyManager()), arrayOf(trust), SecureRandom()) }
        val socket = context.socketFactory.createSocket() as SSLSocket
        try {
            socket.enabledProtocols = socket.supportedProtocols.filter { it == "TLSv1.2" || it == "TLSv1.3" }.toTypedArray()
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
            socket.soTimeout = readTimeoutMs
            socket.startHandshake()
            return socket
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw e
        }
    }

    class CertificateMismatch : CertificateException("certificate mismatch")

    companion object {
        fun fingerprint(cert: X509Certificate): String =
            MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }

        fun encode(cert: X509Certificate): String = Base64.encodeToString(cert.encoded, Base64.NO_WRAP)

        fun decode(value: String): X509Certificate =
            CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(Base64.decode(value, Base64.NO_WRAP))) as X509Certificate

        fun peerCertificate(socket: SSLSocket): X509Certificate =
            socket.session.peerCertificates.first() as X509Certificate

        /** True if the throwable chain contains a pinning failure. */
        fun isMismatch(t: Throwable): Boolean {
            var e: Throwable? = t
            while (e != null) { if (e is CertificateMismatch) return true; e = e.cause }
            return false
        }
    }
}
