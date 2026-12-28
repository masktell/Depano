package depano.verification

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/** Version plus récente de l'application, à télécharger par le navigateur. */
data class MiseAJour(val numero: String, val adresse: String)

private const val PUBLICATIONS = "https://api.github.com/repos/masktell/Depano/releases/latest"
private const val FICHIERS = "https://github.com/masktell/Depano/releases/download/"
const val APPLICATION_AIDANT = "Depano-S.apk"
const val APPLICATION_PROCHE = "Depano-C.apk"

// Même règle dans Dépano C (MiseAJour.cs).
private val FORME = Regex("v([0-9]{1,5})\\.([0-9]{1,5})\\.([0-9]{1,5})")

/** Cherche la dernière version publiée. Null s'il n'y a rien de nouveau ou pas de réponse. */
suspend fun chercherMiseAJour(actuelle: String, fichier: String = APPLICATION_AIDANT, adresse: String = PUBLICATIONS): MiseAJour? = withContext(Dispatchers.IO) {
    val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    try {
        client.newCall(Request.Builder().url(adresse).header("User-Agent", "Depano").build()).execute().use {
            if (it.isSuccessful) lireMiseAJour(it.body.string(), actuelle, fichier) else null
        }
    } catch (_: IOException) {
        null
    }
}

/** Lit la description d'une version publiée. Seule l'application rangée avec le projet est acceptée. */
internal fun lireMiseAJour(reponse: String, actuelle: String, fichier: String = APPLICATION_AIDANT): MiseAJour? {
    val publication = try {
        Json.parseToJsonElement(reponse) as? JsonObject
    } catch (_: SerializationException) {
        null
    } ?: return null
    val nom = publication["tag_name"].texte() ?: return null
    val (nouveau, ancien) = (nombre(nom) ?: return null) to (nombre("v$actuelle") ?: return null)
    if (nouveau <= ancien) return null
    val adresse = "$FICHIERS$nom/$fichier"
    val presente = (publication["assets"] as? JsonArray).orEmpty().any { (it as? JsonObject)?.get("browser_download_url").texte() == adresse }
    return if (presente) MiseAJour(nom.drop(1), adresse) else null
}

/** Numéro de version en un seul nombre, pour comparer. */
private fun nombre(nom: String): Long? =
    FORME.matchEntire(nom)?.groupValues?.drop(1)?.fold(0L) { total, partie -> total * 100_000 + partie.toLong() }

private fun JsonElement?.texte() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
