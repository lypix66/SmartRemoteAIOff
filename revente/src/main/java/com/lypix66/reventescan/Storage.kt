package com.lypix66.reventescan

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** API key encrypted with a hardware-backed Android Keystore key. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var model: String
        get() = prefs.getString("model", MODELS.first().first)!!
        set(v) = prefs.edit().putString("model", v).apply()

    var apiKey: String?
        get() = prefs.getString("key", null)?.let { runCatching { decrypt(it) }.getOrNull() }
        set(v) = prefs.edit().putString("key", v?.let { encrypt(it.trim()) }).apply()

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    private fun encrypt(value: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        return Base64.encodeToString(c.iv + c.doFinal(value.toByteArray()), Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, bytes, 0, 12)) }
        return String(c.doFinal(bytes, 12, bytes.size - 12))
    }

    companion object {
        private const val ALIAS = "revente-api-key"
        /** model id to label. Opus is the most accurate; Sonnet/Haiku are cheaper per scan. */
        val MODELS = listOf(
            "claude-opus-5-5" to "Opus 5.5 · le plus précis",
            "claude-sonnet-5-5" to "Sonnet 5.5 · bon compromis, ~2× moins cher",
            "claude-haiku-5-5" to "Haiku 5.5 · le moins cher, moins précis",
        )
    }
}

data class HistoryEntry(val id: Long, val date: Long, val photo: String?, val purchasePrice: Double?, val condition: String, val reportJson: String) {
    val report: Report? get() = Report.parse(reportJson)
}

/** Scan history stored in the app's private files (JSON + thumbnail). */
class History(private val context: Context) {
    private val file = File(context.filesDir, "history.json")

    fun all(): List<HistoryEntry> = runCatching {
        val a = JSONArray(file.readText())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            HistoryEntry(o.getLong("id"), o.getLong("date"), o.optString("photo").ifBlank { null },
                if (o.isNull("price")) null else o.optDouble("price"), o.optString("condition"), o.getString("report"))
        }.sortedByDescending { it.date }
    }.getOrDefault(emptyList())

    fun add(report: Report, firstPhoto: ByteArray?, purchasePrice: Double?, condition: String): HistoryEntry {
        val id = System.currentTimeMillis()
        val photo = firstPhoto?.let { File(context.filesDir, "scan_$id.jpg").apply { writeBytes(it) }.absolutePath }
        val entry = HistoryEntry(id, id, photo, purchasePrice, condition, report.raw)
        save(listOf(entry) + all())
        return entry
    }

    fun delete(id: Long) {
        all().firstOrNull { it.id == id }?.photo?.let { File(it).delete() }
        save(all().filterNot { it.id == id })
    }

    private fun save(list: List<HistoryEntry>) {
        val a = JSONArray()
        list.take(200).forEach { e ->
            a.put(JSONObject().put("id", e.id).put("date", e.date).put("photo", e.photo ?: "")
                .put("price", e.purchasePrice ?: JSONObject.NULL).put("condition", e.condition).put("report", e.reportJson))
        }
        file.writeText(a.toString())
    }
}
