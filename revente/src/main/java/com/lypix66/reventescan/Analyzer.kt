package com.lypix66.reventescan

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.AuthenticationException
import com.anthropic.errors.RateLimitException
import com.anthropic.models.messages.Base64ImageSource
import com.anthropic.models.messages.ContentBlockParam
import com.anthropic.models.messages.ImageBlockParam
import com.anthropic.models.messages.Message
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import com.anthropic.models.messages.TextBlockParam
import com.anthropic.models.messages.WebSearchTool20250305
import com.anthropic.models.messages.WebSearchTool20260209
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Base64

data class ScanInput(
    val photos: List<ByteArray>,
    val purchasePrice: Double?,
    val condition: String,
    val note: String,
)

class AnalysisException(message: String) : Exception(message)

/**
 * Sends the photos to Claude, which identifies the item and searches the web for real listings
 * (Vinted, Leboncoin, buy-back stores) before answering with a JSON report.
 */
class Analyzer(private val apiKey: String, private val model: String) {

    private val client: AnthropicClient by lazy { AnthropicOkHttpClient.builder().apiKey(apiKey).build() }

    suspend fun analyze(input: ScanInput): Report = withContext(Dispatchers.IO) {
        val content = buildList {
            input.photos.forEach { jpeg ->
                add(ContentBlockParam.ofImage(
                    ImageBlockParam.builder().source(
                        Base64ImageSource.builder()
                            .mediaType(Base64ImageSource.MediaType.IMAGE_JPEG)
                            .data(Base64.getEncoder().encodeToString(jpeg))
                            .build(),
                    ).build(),
                ))
            }
            add(ContentBlockParam.ofText(TextBlockParam.builder().text(userPrompt(input)).build()))
        }

        var builder = MessageCreateParams.builder()
            .model(model)
            .maxTokens(16000L)
            .system(SYSTEM_PROMPT)
            .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.MEDIUM).build())
            .addUserMessageOfContentBlockParams(content)
        // The dynamic-filtering web search variant is not available on Haiku: use the basic one there.
        builder = if (model.contains("haiku")) builder.addTool(WebSearchTool20250305.builder().maxUses(8L).build())
        else builder.addTool(WebSearchTool20260209.builder().maxUses(8L).build())
        if (model.startsWith("claude-opus-5") || model.startsWith("claude-fable-5")) {
            // Server-side fallback if the main model declines the request.
            builder = builder.putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01")
                .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"))
        }

        var response: Message = call(builder.build())
        // Web search runs a server-side loop; it may pause and must be resumed with the same history.
        var continuations = 0
        while (response.stopReason().orElse(null) == StopReason.PAUSE_TURN && continuations < 4) {
            builder = builder.addMessage(response)
            response = call(builder.build())
            continuations++
        }
        if (response.stopReason().orElse(null) == StopReason.REFUSAL) throw AnalysisException("L'IA a refusé d'analyser cette image.")

        val text = response.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("\n")
        Report.parse(text) ?: throw AnalysisException("Réponse illisible. Réessaie avec une photo plus nette.")
    }

    private fun call(params: MessageCreateParams): Message = try {
        client.messages().create(params)
    } catch (e: AuthenticationException) {
        throw AnalysisException("Clé API invalide. Vérifie-la dans Réglages.")
    } catch (e: RateLimitException) {
        throw AnalysisException("Trop de requêtes. Attends une minute et réessaie.")
    } catch (e: AnthropicServiceException) {
        throw AnalysisException("Erreur du service IA (${e.statusCode()}). Vérifie ton crédit sur console.anthropic.com.")
    } catch (e: Exception) {
        throw AnalysisException("Pas de connexion Internet ou délai dépassé.")
    }

    private fun userPrompt(input: ScanInput) = buildString {
        appendLine("Analyse l'objet sur ${if (input.photos.size > 1) "ces photos" else "cette photo"}.")
        appendLine("État déclaré par le vendeur : ${input.condition}.")
        input.purchasePrice?.let { appendLine("Prix d'achat proposé : %.2f €.".format(it)) }
        if (input.note.isNotBlank()) appendLine("Précisions : ${input.note}")
    }

    companion object {
        val SYSTEM_PROMPT = """
Tu es un expert de l'achat-revente d'occasion en France. L'utilisateur revend surtout sur Vinted, Leboncoin et auprès des magasins de reprise (Cash Express, Easy Cash, Cash Converters).

Méthode :
1. Identifie précisément l'objet (marque, modèle, référence, capacité, taille, couleur…) à partir des photos. Si l'identification est incertaine, dis-le.
2. Utilise la recherche web pour trouver des prix RÉELS et récents : annonces Vinted (vinted.fr), Leboncoin (leboncoin.fr), et prix des magasins Cash Express (cashexpress.fr), Easy Cash (easycash.fr), Cash Converters (cashconverters.fr). Complète avec eBay ou Back Market si utile.
3. Ne JAMAIS inventer un prix. Si tu ne trouves pas de données pour une plateforme, mets les prix à null et explique-le.
4. Les magasins de reprise rachètent bien en dessous de leur prix de vente en boutique. Si tu ne trouves que leur prix de vente, estime le prix de reprise et indique clairement que c'est une estimation.
5. Estime la demande (facilité et rapidité de vente) à partir du nombre d'annonces, des prix et de la popularité du produit.
6. Tiens compte de l'état déclaré.
7. Rédige une annonce prête à publier (titre accrocheur avec marque/modèle, description honnête, mots-clés).

Réponds UNIQUEMENT avec un objet JSON valide, sans texte autour, avec exactement cette structure :
{
  "objet": {"nom": string, "marque": string|null, "modele": string|null, "categorie": string, "confiance_identification": "haute"|"moyenne"|"faible"},
  "plateformes": [
    {"nom": "Vinted"|"Leboncoin"|"Reprise Cash Express"|"Reprise Easy Cash"|"Reprise Cash Converters"|string,
     "prix_min": number|null, "prix_max": number|null, "prix_conseille": number|null,
     "nb_annonces_trouvees": number|null, "estimation": boolean, "commentaire": string}
  ],
  "demande": {"niveau": "forte"|"moyenne"|"faible", "delai_vente": string, "explication": string},
  "meilleure_option": {"plateforme": string, "raison": string},
  "prix_achat_max_conseille": number|null,
  "annonce": {"titre": string, "description": string, "mots_cles": [string]},
  "conseils": [string],
  "fiabilite": "haute"|"moyenne"|"faible",
  "sources": [{"titre": string, "url": string}]
}
Tous les prix sont en euros. "estimation" vaut true si le prix n'est pas directement tiré d'annonces trouvées.
""".trimIndent()
    }
}
