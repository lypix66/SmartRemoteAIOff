package com.lypix66.reventescan

import org.json.JSONArray
import org.json.JSONObject

data class PlatformPrice(
    val name: String,
    val min: Double?,
    val max: Double?,
    val suggested: Double?,
    val listingsFound: Int?,
    val estimated: Boolean,
    val comment: String,
)

data class Source(val title: String, val url: String)

data class Report(
    val name: String,
    val brand: String?,
    val model: String?,
    val category: String,
    val identificationConfidence: String,
    val platforms: List<PlatformPrice>,
    val demandLevel: String,
    val saleDelay: String,
    val demandExplanation: String,
    val bestPlatform: String,
    val bestReason: String,
    val maxPurchasePrice: Double?,
    val listingTitle: String,
    val listingDescription: String,
    val keywords: List<String>,
    val tips: List<String>,
    val reliability: String,
    val sources: List<Source>,
    val raw: String,
) {
    companion object {
        /** Extracts the JSON object from the model's answer (tolerates text or code fences around it). */
        fun parse(text: String): Report? = runCatching {
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            val json = text.substring(start, end + 1)
            val o = JSONObject(json)
            val objet = o.optJSONObject("objet") ?: JSONObject()
            val demande = o.optJSONObject("demande") ?: JSONObject()
            val best = o.optJSONObject("meilleure_option") ?: JSONObject()
            val annonce = o.optJSONObject("annonce") ?: JSONObject()
            Report(
                name = objet.optString("nom", "Objet"),
                brand = objet.optStringOrNull("marque"),
                model = objet.optStringOrNull("modele"),
                category = objet.optString("categorie", ""),
                identificationConfidence = objet.optString("confiance_identification", "moyenne"),
                platforms = (o.optJSONArray("plateformes") ?: JSONArray()).objects().map { p ->
                    PlatformPrice(
                        name = p.optString("nom"),
                        min = p.optDoubleOrNull("prix_min"),
                        max = p.optDoubleOrNull("prix_max"),
                        suggested = p.optDoubleOrNull("prix_conseille"),
                        listingsFound = p.optDoubleOrNull("nb_annonces_trouvees")?.toInt(),
                        estimated = p.optBoolean("estimation", false),
                        comment = p.optString("commentaire", ""),
                    )
                },
                demandLevel = demande.optString("niveau", "moyenne"),
                saleDelay = demande.optString("delai_vente", ""),
                demandExplanation = demande.optString("explication", ""),
                bestPlatform = best.optString("plateforme", ""),
                bestReason = best.optString("raison", ""),
                maxPurchasePrice = o.optDoubleOrNull("prix_achat_max_conseille"),
                listingTitle = annonce.optString("titre", ""),
                listingDescription = annonce.optString("description", ""),
                keywords = (annonce.optJSONArray("mots_cles") ?: JSONArray()).strings(),
                tips = (o.optJSONArray("conseils") ?: JSONArray()).strings(),
                reliability = o.optString("fiabilite", "moyenne"),
                sources = (o.optJSONArray("sources") ?: JSONArray()).objects().map { Source(it.optString("titre"), it.optString("url")) }
                    .filter { it.url.startsWith("http") },
                raw = json,
            )
        }.getOrNull()

        private fun JSONObject.optStringOrNull(key: String): String? =
            if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() && it != "null" }

        private fun JSONObject.optDoubleOrNull(key: String): Double? =
            if (!has(key) || isNull(key)) null else optDouble(key).takeIf { !it.isNaN() }

        private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
        private fun JSONArray.strings(): List<String> = (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }
    }
}
