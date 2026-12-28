package depano.verification

import java.io.IOException
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.add
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

// Même règle dans Dépano C (Reglages.cs).
private val ADRESSE = Regex("""(?:https://|wss://)?((?:[a-z0-9-]+\.)+[a-z0-9-]+(?::[0-9]{1,5})?(?:/[a-z0-9._~-]+)*)/?""", RegexOption.IGNORE_CASE)

/**
 * Adresse complète du serveur, chez n'importe quel hébergeur, sans barre oblique finale. « https:// » est ajouté
 * s'il manque. Null si ce n'est pas une adresse chiffrée.
 */
fun lireAdresse(saisie: String): String? =
    ADRESSE.matchEntire(saisie.trim())?.let { "https://${it.groupValues[1]}".toHttpUrlOrNull() }?.toString()?.removeSuffix("/")

sealed interface Installation {
    data class Faite(val adresse: String) : Installation

    /** Jeton faux, périmé, ou sans les droits nécessaires. */
    data object JetonRefuse : Installation
    data object Injoignable : Installation
    data class Echec(val message: String) : Installation
}

/** Installe ou met à jour le serveur sur le compte Cloudflare de l'aidant. Le jeton n'est gardé nulle part. */
class ServeurAidant(private val api: String = "https://api.cloudflare.com/client/v4") {
    private class Refus(val statut: Int, message: String) : Exception(message)

    private val client = OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build()

    suspend fun installer(jeton: String, programme: String): Installation = withContext(Dispatchers.IO) {
        val propre = jeton.trim()
        if (propre.isEmpty() || propre.any { it !in '!'..'~' }) return@withContext Installation.JetonRefuse
        fun appeler(methode: String, chemin: String, corps: RequestBody? = null): JsonElement? = appeler(propre, methode, chemin, corps)
        try {
            val compte = (appeler("GET", "/accounts") as? JsonArray)?.firstOrNull()?.texte("id")
                ?: return@withContext Installation.JetonRefuse
            val base = "/accounts/$compte/workers"
            val domaine = domaine(base, ::appeler)
            val dejaCree = (appeler("GET", "$base/scripts") as? JsonArray).orEmpty()
                .any { it.texte("id") == NOM && it.texte("migration_tag") == VERSION_SALLES }
            appeler("PUT", "$base/scripts/$NOM", envoi(programme, dejaCree))
            appeler("POST", "$base/scripts/$NOM/subdomain", json(buildJsonObject { put("enabled", true) }))
            Installation.Faite("https://$NOM.$domaine.workers.dev")
        } catch (e: Refus) {
            if (e.statut == 401 || e.statut == 403) Installation.JetonRefuse else Installation.Echec(e.message.orEmpty())
        } catch (_: IOException) {
            Installation.Injoignable
        }
    }

    /** Un compte neuf n'a pas encore d'adresse en workers.dev. */
    private fun domaine(base: String, appeler: (String, String, RequestBody?) -> JsonElement?): String {
        val existant = try {
            appeler("GET", "$base/subdomain", null)?.texte("subdomain")
        } catch (e: Refus) {
            if (e.statut == 401 || e.statut == 403) throw e
            null
        }
        if (!existant.isNullOrEmpty()) return existant
        val hasard = ByteArray(4).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        val propose = "aide-$hasard"
        return appeler("PUT", "$base/subdomain", json(buildJsonObject { put("subdomain", propose) }))?.texte("subdomain") ?: propose
    }

    /** Mêmes réglages que serveur/wrangler.jsonc. */
    private fun envoi(programme: String, dejaCree: Boolean): RequestBody {
        val reglages = buildJsonObject {
            put("main_module", "index.js")
            put("compatibility_date", "2026-12-01")
            putJsonArray("bindings") {
                addJsonObject {
                    put("type", "durable_object_namespace")
                    put("name", "SEANCES")
                    put("class_name", "Seance")
                }
                addJsonObject {
                    put("type", "ratelimit")
                    put("name", "LIMITE_IP")
                    put("namespace_id", "4801")
                    putJsonObject("simple") {
                        put("limit", 10)
                        put("period", 60)
                    }
                }
            }
            putJsonArray("keep_bindings") { add("secret_text") }
            if (!dejaCree) {
                putJsonObject("migrations") {
                    put("new_tag", VERSION_SALLES)
                    putJsonArray("new_sqlite_classes") { add("Seance") }
                }
            }
        }
        return MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("metadata", null, json(reglages))
            .addFormDataPart("index.js", "index.js", programme.toRequestBody("application/javascript+module".toMediaType()))
            .build()
    }

    private fun appeler(jeton: String, methode: String, chemin: String, corps: RequestBody?): JsonElement? {
        val demande = Request.Builder().url(api + chemin).header("Authorization", "Bearer $jeton").method(methode, corps).build()
        client.newCall(demande).execute().use { reponse ->
            val m = try {
                Json.parseToJsonElement(reponse.body.string()) as? JsonObject
            } catch (_: SerializationException) {
                null
            }
            if (!reponse.isSuccessful) {
                throw Refus(reponse.code, (m?.get("errors") as? JsonArray)?.firstOrNull()?.texte("message") ?: "Erreur ${reponse.code}")
            }
            return m?.get("result")
        }
    }

    private fun json(m: JsonObject) = m.toString().toRequestBody("application/json".toMediaType())
    private fun JsonElement.texte(champ: String) = ((this as? JsonObject)?.get(champ) as? JsonPrimitive)?.contentOrNull

    companion object {
        private const val NOM = "depano"
        private const val VERSION_SALLES = "v1"

        /** Page de Cloudflare où le jeton est déjà rempli avec les droits nécessaires. */
        const val PAGE_JETON = "https://dash.cloudflare.com/profile/api-tokens?permissionGroupKeys=" +
            "%5B%7B%22key%22%3A%22workers_scripts%22%2C%22type%22%3A%22edit%22%7D%2C" +
            "%7B%22key%22%3A%22account_settings%22%2C%22type%22%3A%22read%22%7D%5D&accountId=%2A&zoneId=all&name=Depano"
        const val PAGE_COMPTE = "https://dash.cloudflare.com/sign-up"
    }
}
