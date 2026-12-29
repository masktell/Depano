package depano.verification

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Message reçu une fois le PC vérifié. */
sealed interface MessageRecu

/** `numero` désigne la connexion : chaque reprise en crée une nouvelle. */
data class Offre(val sdp: String, val numero: Int = 1) : MessageRecu
data class Reponse(val sdp: String, val numero: Int = 1) : MessageRecu

/** Adresse par laquelle l'autre appareil peut être joint. */
data class Candidat(val texte: String, val mid: String?, val index: Int, val numero: Int = 1) : MessageRecu
data object Fin : MessageRecu

/** L'appareil aidé dit ce qu'il est, dès que l'aidant est vérifié. Un PC n'envoie rien. */
data object AppareilTelephone : MessageRecu

/** Le téléphone a perdu la connexion et en demande une nouvelle. */
data class Reprendre(val numero: Int) : MessageRecu

/** Produit par la liaison elle-même : après une coupure, l'échange est de nouveau possible. */
data object Retablie : MessageRecu

/** Demande au serveur des identifiants récents pour le relais. Réservé à l'appareil aidé. */
data object DemanderRelais : MessageRecu

/** Donné en clair par le serveur, seul message à ne pas venir du PC. */
data class Relais(val serveurs: List<ServeurIce>, val secours: Secours? = null) : MessageRecu

/** Liaison par le serveur, pour deux appareils qui ne se joignent pas directement. */
data class Secours(val adresse: String, val jeton: String)

data class ServeurIce(val urls: List<String>, val utilisateur: String?, val motDePasse: String?)

internal object Negociation {
    /** Une fois chiffré, le message tient dans les 16 Kio acceptés par le serveur. */
    private const val TAILLE_MAXIMUM = 11 * 1024
    private val PROTOCOLES = listOf("stun:", "turn:", "turns:")

    fun ecrire(message: MessageRecu): ByteArray {
        val json = buildJsonObject {
            when (message) {
                is Offre -> { put("k", "offre"); put("sdp", message.sdp); put("n", message.numero) }
                is Reponse -> { put("k", "reponse"); put("sdp", message.sdp); put("n", message.numero) }
                is Candidat -> {
                    put("k", "candidat")
                    put("c", message.texte)
                    message.mid?.let { put("mid", it) }
                    put("i", message.index)
                    put("n", message.numero)
                }
                Fin -> put("k", "fin")
                AppareilTelephone -> put("k", "telephone")
                is Reprendre -> { put("k", "reprendre"); put("n", message.numero) }
                is Relais, Retablie, DemanderRelais -> throw IllegalArgumentException("Message sans envoi possible")
            }
        }
        return json.toString().toByteArray().also { require(it.size <= TAILLE_MAXIMUM) { "Message trop long" } }
    }

    /** Renvoie null pour un message inconnu ou incomplet. */
    fun lire(clair: ByteArray): MessageRecu? {
        val m = lire(clair.decodeToString())
        return when (m.texte("k")) {
            "offre" -> Offre(m.texte("sdp") ?: return null, m.entier("n") ?: return null)
            "reponse" -> Reponse(m.texte("sdp") ?: return null, m.entier("n") ?: return null)
            "candidat" -> Candidat(
                m.texte("c") ?: return null, m.texte("mid"), m.entier("i") ?: return null, m.entier("n") ?: return null,
            )
            "fin" -> Fin
            "telephone" -> AppareilTelephone
            "reprendre" -> Reprendre(m.entier("n") ?: return null)
            else -> null
        }
    }

    fun lireRelais(m: JsonObject): Relais? {
        val liste = m["iceServers"] as? JsonArray ?: return null
        return Relais(
            liste.filterIsInstance<JsonObject>().mapNotNull { s ->
                val urls = when (val u = s["urls"]) {
                    is JsonArray -> u.toList()
                    else -> listOfNotNull(u)
                }.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }.filter { u -> PROTOCOLES.any(u::startsWith) }
                if (urls.isEmpty()) null else ServeurIce(urls, s.texte("username"), s.texte("credential"))
            },
        )
    }
}
