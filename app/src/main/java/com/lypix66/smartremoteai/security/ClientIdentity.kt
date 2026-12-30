package com.lypix66.smartremoteai.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.Date
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.security.auth.x500.X500Principal

/**
 * The phone's identity towards the TV: an RSA-2048 key pair generated inside Android Keystore
 * (private key never leaves secure hardware) with a self-signed certificate.
 * The TV remembers this certificate after PIN pairing.
 */
class ClientIdentity {
    private val keyStore: KeyStore by lazy { KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) } }

    @Synchronized
    private fun ensureKey() {
        if (keyStore.containsAlias(ALIAS)) return
        val now = System.currentTimeMillis()
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, ANDROID_KEYSTORE)
        generator.initialize(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                .setKeySize(2048)
                // TLS 1.2 signs with PKCS#1, TLS 1.3 with PSS; NONE allows the TLS stack to hash itself.
                .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1, KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                .setCertificateSubject(X500Principal("CN=SmartRemote AI, O=SmartRemote"))
                .setCertificateSerialNumber(BigInteger.valueOf(now))
                .setCertificateNotBefore(Date(now - 86_400_000L))
                .setCertificateNotAfter(Date(now + 20L * 365 * 86_400_000L))
                .build(),
        )
        generator.generateKeyPair()
    }

    val certificate: X509Certificate
        get() { ensureKey(); return keyStore.getCertificate(ALIAS) as X509Certificate }

    val publicKey: RSAPublicKey get() = certificate.publicKey as RSAPublicKey

    private val privateKey: PrivateKey
        get() { ensureKey(); return keyStore.getKey(ALIAS, null) as PrivateKey }

    /** Raw PKCS#1 v1.5 signature of pre-hashed data (ADB authentication). */
    fun signPkcs1Raw(data: ByteArray): ByteArray =
        java.security.Signature.getInstance("NONEwithRSA").run { initSign(privateKey); update(data); sign() }

    /** Forgets the identity: every TV will require a new pairing. */
    fun reset() { if (keyStore.containsAlias(ALIAS)) keyStore.deleteEntry(ALIAS) }

    fun keyManager(): X509ExtendedKeyManager = object : X509ExtendedKeyManager() {
        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
        override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
        override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS
        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
        override fun getCertificateChain(alias: String?): Array<X509Certificate> = arrayOf(certificate)
        override fun getPrivateKey(alias: String?): PrivateKey = privateKey
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "smartremote-client-v2"
    }
}
