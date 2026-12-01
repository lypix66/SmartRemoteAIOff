package com.lypix66.carnetvente

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.Locale

enum class Status(val label: String) { STOCK("En stock"), LISTED("En vente"), SOLD("Vendu"), SHIPPED("Expédié") }

val PLATFORMS = listOf("Vinted", "Leboncoin", "eBay", "Cash Express", "Easy Cash", "Cash Converters", "Autre")
val CONDITIONS = listOf("Neuf avec étiquette", "Neuf sans étiquette", "Très bon état", "Bon état", "Satisfaisant")

data class Item(
    val id: Long = System.currentTimeMillis(),
    val name: String = "",
    val brand: String = "",
    val size: String = "",
    val category: String = "",
    val condition: String = "Bon état",
    val photos: List<String> = emptyList(),
    val purchasePrice: Double? = null,
    val purchaseDate: Long = System.currentTimeMillis(),
    val purchasePlace: String = "",
    val status: Status = Status.STOCK,
    val platform: String = "",
    val listedPrice: Double? = null,
    val listedDate: Long? = null,
    val soldPrice: Double? = null,
    val soldDate: Long? = null,
    val fees: Double? = null,
    val shippingCost: Double? = null,
    val notes: String = "",
) {
    val isSold get() = status == Status.SOLD || status == Status.SHIPPED

    /** Net profit once sold: sale price minus purchase, fees and shipping paid by the seller. */
    val profit: Double?
        get() = soldPrice?.let { it - (purchasePrice ?: 0.0) - (fees ?: 0.0) - (shippingCost ?: 0.0) }

    /** Days an item has been listed without selling. */
    fun daysListed(now: Long = System.currentTimeMillis()): Int? =
        if (status == Status.LISTED) listedDate?.let { ((now - it) / 86_400_000L).toInt() } else null

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("brand", brand); put("size", size); put("category", category)
        put("condition", condition); put("photos", JSONArray(photos)); put("status", status.name); put("platform", platform)
        put("purchaseDate", purchaseDate); put("purchasePlace", purchasePlace); put("notes", notes)
        putOpt("purchasePrice", purchasePrice); putOpt("listedPrice", listedPrice); putOpt("listedDate", listedDate)
        putOpt("soldPrice", soldPrice); putOpt("soldDate", soldDate); putOpt("fees", fees); putOpt("shippingCost", shippingCost)
    }

    companion object {
        private fun JSONObject.dbl(k: String) = if (has(k) && !isNull(k)) optDouble(k).takeIf { !it.isNaN() } else null
        private fun JSONObject.lng(k: String) = if (has(k) && !isNull(k)) optLong(k) else null

        fun fromJson(o: JSONObject) = Item(
            id = o.getLong("id"), name = o.optString("name"), brand = o.optString("brand"), size = o.optString("size"),
            category = o.optString("category"), condition = o.optString("condition", "Bon état"),
            photos = o.optJSONArray("photos")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
            purchasePrice = o.dbl("purchasePrice"), purchaseDate = o.optLong("purchaseDate", System.currentTimeMillis()),
            purchasePlace = o.optString("purchasePlace"),
            status = runCatching { Status.valueOf(o.optString("status")) }.getOrDefault(Status.STOCK),
            platform = o.optString("platform"), listedPrice = o.dbl("listedPrice"), listedDate = o.lng("listedDate"),
            soldPrice = o.dbl("soldPrice"), soldDate = o.lng("soldDate"), fees = o.dbl("fees"),
            shippingCost = o.dbl("shippingCost"), notes = o.optString("notes"),
        )
    }
}

data class Template(val id: Long = System.currentTimeMillis(), val name: String, val title: String, val body: String) {
    /** Replaces {nom} {marque} {taille} {etat} {prix} {categorie}. */
    fun fill(item: Item): Pair<String, String> {
        fun r(s: String) = s.replace("{nom}", item.name).replace("{marque}", item.brand).replace("{taille}", item.size)
            .replace("{etat}", item.condition.lowercase(Locale.FRANCE)).replace("{categorie}", item.category)
            .replace("{prix}", item.listedPrice?.let { money(it) } ?: "")
            .replace(Regex(" {2,}"), " ").trim()
        return r(title) to r(body)
    }
}

data class Settings(val remindersOn: Boolean = true, val staleDays: Int = 14, val shipReminderDays: Int = 2)

/** All data in one JSON file in the app's private storage (included in Android backups). */
class Repository(private val context: Context) {
    private val file = File(context.filesDir, "carnet.json")
    private val _items = MutableStateFlow<List<Item>>(emptyList())
    val items: StateFlow<List<Item>> = _items.asStateFlow()
    private val _templates = MutableStateFlow<List<Template>>(emptyList())
    val templates: StateFlow<List<Template>> = _templates.asStateFlow()
    private val _settings = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    init { load() }

    @Synchronized
    private fun load() {
        val root = runCatching { JSONObject(file.readText()) }.getOrNull() ?: JSONObject()
        _items.value = root.optJSONArray("items")?.let { a -> (0 until a.length()).mapNotNull { runCatching { Item.fromJson(a.getJSONObject(it)) }.getOrNull() } } ?: emptyList()
        _templates.value = root.optJSONArray("templates")?.let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.map { Template(it.getLong("id"), it.optString("name"), it.optString("title"), it.optString("body")) }
        } ?: DEFAULT_TEMPLATES
        _settings.value = root.optJSONObject("settings")?.let {
            Settings(it.optBoolean("remindersOn", true), it.optInt("staleDays", 14), it.optInt("shipReminderDays", 2))
        } ?: Settings()
    }

    @Synchronized
    private fun save() {
        val root = JSONObject()
            .put("items", JSONArray(_items.value.map { it.toJson() }))
            .put("templates", JSONArray(_templates.value.map { JSONObject().put("id", it.id).put("name", it.name).put("title", it.title).put("body", it.body) }))
            .put("settings", JSONObject().put("remindersOn", _settings.value.remindersOn).put("staleDays", _settings.value.staleDays).put("shipReminderDays", _settings.value.shipReminderDays))
        val tmp = File(file.parentFile, "carnet.json.tmp")
        tmp.writeText(root.toString())
        tmp.renameTo(file)
    }

    fun get(id: Long) = _items.value.firstOrNull { it.id == id }

    fun upsert(item: Item) {
        _items.value = listOf(item) + _items.value.filterNot { it.id == item.id }
        save()
    }

    fun delete(id: Long) {
        get(id)?.photos?.forEach { File(it).delete() }
        _items.value = _items.value.filterNot { it.id == id }
        save()
    }

    fun upsertTemplate(t: Template) { _templates.value = _templates.value.filterNot { it.id == t.id } + t; save() }
    fun deleteTemplate(id: Long) { _templates.value = _templates.value.filterNot { it.id == id }; save() }
    fun updateSettings(s: Settings) { _settings.value = s; save() }

    fun newPhotoFile(): File = File(context.filesDir, "photos").apply { mkdirs() }.let { File(it, "p_${System.currentTimeMillis()}.jpg") }

    companion object {
        val DEFAULT_TEMPLATES = listOf(
            Template(1, "Vêtement", "{marque} {nom} taille {taille}",
                "{nom} {marque}, taille {taille}, {etat}.\nPorté avec soin, aucun défaut visible.\nEnvoi rapide et soigné 📦\nN'hésitez pas si vous avez des questions !"),
            Template(2, "Électronique", "{marque} {nom} – {etat}",
                "{marque} {nom} en {etat}.\nTesté et fonctionnel.\nVendu avec : (accessoires)\nEnvoi protégé, remise en main propre possible."),
            Template(3, "Jeu / livre", "{nom} – {etat}", "{nom}, {etat}.\nComplet, vérifié avant envoi.\nLot possible, n'hésitez pas à regarder mes autres annonces !"),
        )
    }
}

fun money(v: Double): String = if (v % 1.0 == 0.0) "${v.toLong()} €" else "%.2f €".format(Locale.FRANCE, v)

fun parseMoney(s: String): Double? = s.replace(',', '.').replace("€", "").trim().toDoubleOrNull()

data class Stats(
    val invested: Double, val revenue: Double, val profit: Double, val soldCount: Int, val stockCount: Int,
    val stockValue: Double, val avgDaysToSell: Double?, val byPlatform: List<Pair<String, Double>>,
    val byMonth: List<Pair<String, Double>>, val dormant: List<Item>,
)

object StatsCalculator {
    fun compute(items: List<Item>, staleDays: Int, now: Long = System.currentTimeMillis()): Stats {
        val sold = items.filter { it.isSold }
        val unsold = items.filterNot { it.isSold }
        val days = sold.mapNotNull { i -> i.soldDate?.let { (it - (i.listedDate ?: i.purchaseDate)) / 86_400_000.0 } }
        val cal = Calendar.getInstance()
        val months = (11 downTo 0).map { back ->
            cal.timeInMillis = now; cal.add(Calendar.MONTH, -back)
            cal.get(Calendar.YEAR) to cal.get(Calendar.MONTH)
        }
        val byMonth = months.map { (y, m) ->
            val label = "%02d/%02d".format(m + 1, y % 100)
            label to sold.filter { it.soldDate != null }.filter { i ->
                cal.timeInMillis = i.soldDate!!; cal.get(Calendar.YEAR) == y && cal.get(Calendar.MONTH) == m
            }.sumOf { it.profit ?: 0.0 }
        }
        return Stats(
            invested = items.sumOf { it.purchasePrice ?: 0.0 },
            revenue = sold.sumOf { it.soldPrice ?: 0.0 },
            profit = sold.sumOf { it.profit ?: 0.0 },
            soldCount = sold.size,
            stockCount = unsold.size,
            stockValue = unsold.sumOf { it.purchasePrice ?: 0.0 },
            avgDaysToSell = days.takeIf { it.isNotEmpty() }?.average(),
            byPlatform = sold.groupBy { it.platform.ifBlank { "Autre" } }.map { (p, l) -> p to l.sumOf { it.profit ?: 0.0 } }.sortedByDescending { it.second },
            byMonth = byMonth,
            dormant = items.filter { (it.daysListed(now) ?: 0) >= staleDays }.sortedByDescending { it.daysListed(now) },
        )
    }
}

/** CSV for Excel/LibreOffice in French locale: ';' separator, ',' decimals, UTF-8 BOM. */
object CsvExport {
    private val header = listOf("Article", "Marque", "Taille", "Catégorie", "État", "Statut", "Plateforme", "Lieu d'achat",
        "Date d'achat", "Prix d'achat", "Prix affiché", "Date mise en vente", "Prix de vente", "Date de vente", "Frais", "Envoi", "Bénéfice", "Notes")

    fun build(items: List<Item>): String {
        val df = java.text.SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE)
        fun d(v: Long?) = v?.let { df.format(java.util.Date(it)) } ?: ""
        fun n(v: Double?) = v?.let { "%.2f".format(Locale.FRANCE, it) } ?: ""
        fun q(s: String) = if (s.any { it == ';' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
        val rows = items.sortedBy { it.purchaseDate }.map { i ->
            listOf(i.name, i.brand, i.size, i.category, i.condition, i.status.label, i.platform, i.purchasePlace, d(i.purchaseDate),
                n(i.purchasePrice), n(i.listedPrice), d(i.listedDate), n(i.soldPrice), d(i.soldDate), n(i.fees), n(i.shippingCost), n(i.profit), i.notes)
        }
        return "﻿" + (listOf(header) + rows).joinToString("\r\n") { r -> r.joinToString(";") { q(it) } }
    }
}
