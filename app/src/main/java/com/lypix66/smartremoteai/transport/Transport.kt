package com.lypix66.smartremoteai.transport

import com.lypix66.smartremoteai.core.RemoteError
import com.lypix66.smartremoteai.protocol.KeyCode
import com.lypix66.smartremoteai.protocol.RemoteProtocol
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket

/** Remote-control protocols supported by the app. The Android TV one lives in ConnectionManager. */
enum class Protocol(val label: String, val idPrefix: String) {
    ANDROID_TV("Android TV Remote", ""),
    FIRE_TV("Fire TV", "firetv:"),
    ROKU("Roku", "roku:"),
    ADB("ADB réseau", "adb:"),
    TCL_NSCREEN("TCL (expérimental)", "tcl:"),
    BLUETOOTH("Bluetooth", "bt:");

    /** Protocols that need a code shown on the TV before they can be used. */
    val needsPairing: Boolean get() = this == ANDROID_TV || this == FIRE_TV

    /** Protocols whose TVs can prove who they are, and so be found again after a change of address. */
    val hasIdentity: Boolean get() = this == ANDROID_TV || this == FIRE_TV || this == ROKU
}

/**
 * A connection to a TV through a protocol other than Android TV Remote.
 * [open] must only return once the TV really answered (verified connection).
 */
interface Transport {
    /** RemoteProtocol.FEATURE_* bitmask, always contains FEATURE_KEY. */
    val features: Int
    val poweredOn: Boolean get() = true
    /** Handshake. [hint] lets the transport tell the user what to do (e.g. accept a prompt on the TV). */
    suspend fun open(hint: (String) -> Unit)
    /** Suspends while the link is healthy, throws when it is lost. */
    suspend fun monitor()
    suspend fun key(code: Int)
    suspend fun text(value: String) { throw RemoteError.Unsupported("La saisie de texte") }
    suspend fun link(url: String) { throw RemoteError.Unsupported("L'ouverture d'applications") }
    fun close()

    companion object {
        const val BASIC = RemoteProtocol.FEATURE_KEY or RemoteProtocol.FEATURE_POWER or RemoteProtocol.FEATURE_VOLUME
    }
}

/** Well-known app identifiers for the shortcut buttons. */
object AppShortcut {
    fun of(url: String): String? = when {
        "youtube" in url -> "youtube"
        "netflix" in url -> "netflix"
        "primevideo" in url || "amazon" in url -> "prime"
        else -> null
    }
}

/** Tiny HTTP/1.0 client for LAN devices (cleartext stays disabled for the rest of the app). */
object LanHttp {
    data class Response(val code: Int, val body: String)

    fun request(host: String, port: Int, method: String, path: String, timeoutMs: Int = 3_000): Response {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), timeoutMs)
            s.soTimeout = timeoutMs
            val req = "$method $path HTTP/1.0\r\nHost: $host:$port\r\nUser-Agent: SmartRemoteAI\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
            s.getOutputStream().apply { write(req.toByteArray()); flush() }
            val raw = readResponse(s.getInputStream())
            val code = raw.lineSequence().firstOrNull()?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: 0
            return Response(code, raw.substringAfter("\r\n\r\n", ""))
        }
    }

    /**
     * Reads one HTTP response. Stops at Content-Length: some TVs ignore "Connection: close" and keep the socket
     * open, and waiting for the end of the stream then turned a perfectly good answer into a timeout.
     */
    internal fun readResponse(input: InputStream): String {
        val buf = ByteArrayOutputStream()
        val chunk = ByteArray(4096)
        var expected = -1 // total size, known once the headers are complete
        var headersDone = false
        while (buf.size() <= 512_000) {
            if (expected in 0..buf.size()) break
            val n = try { input.read(chunk) } catch (e: IOException) { if (headersDone) break else throw e } // slow or abrupt end: keep the answer
            if (n < 0) break
            buf.write(chunk, 0, n)
            if (!headersDone) {
                val text = buf.toString(Charsets.ISO_8859_1.name()) // 1 char = 1 byte
                val end = text.indexOf("\r\n\r\n")
                if (end >= 0) {
                    headersDone = true
                    text.substring(0, end).lineSequence().firstOrNull { it.startsWith("Content-Length:", true) }
                        ?.substringAfter(':')?.trim()?.toIntOrNull()?.let { expected = end + 4 + it }
                }
            }
        }
        return buf.toString(Charsets.UTF_8.name())
    }

    fun tag(xml: String, name: String): String? = Regex("<$name>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)?.trim()
}

/** Android KeyEvent code → protocol-specific key names. null = not available on that protocol. */
object KeyMaps {
    fun roku(code: Int): String? = when (code) {
        KeyCode.HOME -> "Home"; KeyCode.BACK -> "Back"
        KeyCode.DPAD_UP -> "Up"; KeyCode.DPAD_DOWN -> "Down"; KeyCode.DPAD_LEFT -> "Left"; KeyCode.DPAD_RIGHT -> "Right"
        KeyCode.DPAD_CENTER -> "Select"; KeyCode.ENTER -> "Enter"; KeyCode.DEL -> "Backspace"
        KeyCode.MEDIA_PLAY_PAUSE -> "Play"; KeyCode.MEDIA_REWIND -> "Rev"; KeyCode.MEDIA_FAST_FORWARD -> "Fwd"
        KeyCode.VOLUME_UP -> "VolumeUp"; KeyCode.VOLUME_DOWN -> "VolumeDown"; KeyCode.VOLUME_MUTE -> "VolumeMute"
        KeyCode.POWER -> "Power"; KeyCode.SEARCH -> "Search"; KeyCode.MENU -> "Info"; KeyCode.SETTINGS -> "Info"
        KeyCode.TV_INPUT -> "InputHDMI1"
        else -> null
    }

    fun rokuChannel(app: String): String? = when (app) { "youtube" -> "837"; "netflix" -> "12"; "prime" -> "13"; else -> null }

    fun tcl(code: Int): String? = when (code) {
        KeyCode.DPAD_UP -> "TR_KEY_UP"; KeyCode.DPAD_DOWN -> "TR_KEY_DOWN"; KeyCode.DPAD_LEFT -> "TR_KEY_LEFT"; KeyCode.DPAD_RIGHT -> "TR_KEY_RIGHT"
        KeyCode.DPAD_CENTER, KeyCode.ENTER -> "TR_KEY_OK"; KeyCode.BACK -> "TR_KEY_BACK"; KeyCode.HOME -> "TR_KEY_SMARTTV"
        KeyCode.MENU, KeyCode.SETTINGS -> "TR_KEY_MAINMENU"; KeyCode.VOLUME_UP -> "TR_KEY_VOL_UP"; KeyCode.VOLUME_DOWN -> "TR_KEY_VOL_DOWN"
        KeyCode.VOLUME_MUTE -> "TR_KEY_MUTE"; KeyCode.POWER -> "TR_KEY_POWER"; KeyCode.MEDIA_PLAY_PAUSE -> "TR_KEY_PLAY"
        KeyCode.MEDIA_FAST_FORWARD -> "TR_KEY_FF"; KeyCode.MEDIA_REWIND -> "TR_KEY_REWIND"; KeyCode.TV_INPUT -> "TR_KEY_SOURCE"
        else -> null
    }

    /** HID: positive = keyboard usage (page 0x07), negative = consumer usage (page 0x0C). */
    fun hid(code: Int): Int? = when (code) {
        KeyCode.DPAD_UP -> 0x52; KeyCode.DPAD_DOWN -> 0x51; KeyCode.DPAD_LEFT -> 0x50; KeyCode.DPAD_RIGHT -> 0x4F
        KeyCode.DPAD_CENTER, KeyCode.ENTER -> 0x28; KeyCode.DEL -> 0x2A
        KeyCode.HOME -> -0x223; KeyCode.BACK -> -0x224; KeyCode.SEARCH -> -0x221; KeyCode.MENU -> -0x40; KeyCode.POWER -> -0x30
        KeyCode.MEDIA_PLAY_PAUSE -> -0xCD; KeyCode.MEDIA_REWIND -> -0xB4; KeyCode.MEDIA_FAST_FORWARD -> -0xB3
        KeyCode.VOLUME_UP -> -0xE9; KeyCode.VOLUME_DOWN -> -0xEA; KeyCode.VOLUME_MUTE -> -0xE2
        else -> null
    }

    private const val SHIFTED_DIGITS = "!@#$%^&*()"
    private const val PLAIN_PUNCT = "-=[]\\;'`,./"
    private const val SHIFT_PUNCT = "_+{}|:\"~<>?"
    private val PUNCT_USAGES = intArrayOf(0x2D, 0x2E, 0x2F, 0x30, 0x31, 0x33, 0x34, 0x35, 0x36, 0x37, 0x38)

    /** US-layout keyboard usage for a character: (usage, shift) or null. */
    fun hidChar(c: Char): Pair<Int, Boolean>? = when (c) {
        in 'a'..'z' -> (0x04 + (c - 'a')) to false
        in 'A'..'Z' -> (0x04 + (c - 'A')) to true
        in '1'..'9' -> (0x1E + (c - '1')) to false
        '0' -> 0x27 to false
        ' ' -> 0x2C to false
        '\n' -> 0x28 to false
        in SHIFTED_DIGITS -> (0x1E + SHIFTED_DIGITS.indexOf(c)) to true
        in PLAIN_PUNCT -> PUNCT_USAGES[PLAIN_PUNCT.indexOf(c)] to false
        in SHIFT_PUNCT -> PUNCT_USAGES[SHIFT_PUNCT.indexOf(c)] to true
        else -> null
    }
}
