package com.lypix66.smartremoteai.core

import java.io.EOFException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Typed, user-readable errors. Messages are in French and explain what to do. */
sealed class RemoteError(message: String, val fatal: Boolean = false) : Exception(message) {
    class Timeout : RemoteError("La TV ne répond pas. Vérifie qu'elle est allumée et sur le même Wi-Fi que le téléphone.")
    class Refused : RemoteError("La TV refuse la connexion : le service « Android TV Remote » n'est pas actif ou pas installé sur cette TV.")
    class Unreachable : RemoteError("Adresse injoignable. Le téléphone et la TV ne sont peut-être pas sur le même réseau (Wi-Fi invité, isolation des appareils).")
    class BadAddress : RemoteError("Adresse IP invalide.")
    class NoWifi : RemoteError("Le téléphone n'est pas connecté au Wi-Fi.")
    class NotPaired : RemoteError("La TV n'accepte pas ce téléphone : il faut refaire l'appairage.", fatal = true)
    class CertificateChanged : RemoteError("L'identité de la TV a changé (réinitialisation ou autre appareil sur cette IP). Refais l'appairage.", fatal = true)
    class InvalidCode : RemoteError("Code incorrect ou expiré. Vérifie le code affiché sur la TV.")
    class PairingRejected(status: Int) : RemoteError("La TV a refusé l'appairage (code $status). Relance l'appairage.")
    /** The TV hung up during the handshake without saying why: service restarting, or phone no longer paired. */
    class HandshakeDropped : RemoteError("La TV a coupé la connexion pendant l'ouverture : son service de télécommande redémarre peut-être. Nouvel essai…")
    class Disconnected : RemoteError("Connexion interrompue.")
    class NotConnected : RemoteError("Télécommande non connectée.")
    class Unsupported(what: String) : RemoteError("$what n'est pas pris en charge par cette TV.")
    class NoTextField : RemoteError("Aucun champ de texte n'est actif sur la TV. Sélectionne d'abord une barre de recherche sur la TV.")
    class Tls(detail: String?) : RemoteError("Échec de la connexion sécurisée${detail?.let { " ($it)" }.orEmpty()}.")
    class Other(detail: String) : RemoteError(detail)
    class Rejected(detail: String) : RemoteError(detail, fatal = true)
}

/** Maps low-level exceptions to RemoteError. [afterPairing] = connection on the command port. */
fun Throwable.toRemoteError(commandPort: Boolean = false): RemoteError {
    if (this is RemoteError) return this
    val msg = (message.orEmpty() + " " + (cause?.message.orEmpty())).lowercase()
    return when {
        this is SocketTimeoutException || "timed out" in msg || "etimedout" in msg -> RemoteError.Timeout()
        this is ConnectException && ("refused" in msg || "econnrefused" in msg) -> RemoteError.Refused()
        this is NoRouteToHostException || "ehostunreach" in msg || "enetunreach" in msg || "network is unreachable" in msg -> RemoteError.Unreachable()
        this is UnknownHostException -> RemoteError.BadAddress()
        this is ConnectException -> RemoteError.Unreachable()
        // An explicit TLS alert about our certificate = the TV does not know this phone (any more).
        commandPort && this is SSLException && "alert" in msg && "internal" !in msg -> RemoteError.NotPaired()
        commandPort && (this is SSLException || this is EOFException || "reset" in msg || "broken pipe" in msg) -> RemoteError.HandshakeDropped()
        this is SSLException -> RemoteError.Tls(message?.take(80))
        this is EOFException || this is SocketException -> RemoteError.Disconnected()
        else -> RemoteError.Other(message ?: javaClass.simpleName)
    }
}
