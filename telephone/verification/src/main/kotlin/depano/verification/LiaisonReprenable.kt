package depano.verification

import java.io.IOException
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

/** Échange avec l'autre appareil, déjà vérifié. */
interface LiaisonPair {
    /**
     * Lève IllegalArgumentException pour un message trop long, IOException pendant une coupure. Un
     * message refusé n'est jamais envoyé plus tard.
     */
    suspend fun envoyer(message: MessageRecu)

    /** Renvoie null quand la liaison ne peut plus reprendre. */
    suspend fun recevoir(): MessageRecu?

    /** Termine la séance pour les deux appareils. */
    suspend fun terminer()
}

/**
 * Liaison dont l'autre appareil est vérifié. [cotePc] : celui-ci est l'appareil aidé, PC ou téléphone.
 * Le serveur ne voit que des messages chiffrés. Après une coupure, elle revient seule pendant 60 secondes,
 * puis annonce [Retablie]. [secours] est l'adresse à utiliser si les appareils ne se joignent pas directement.
 */
class LiaisonReprenable internal constructor(
    private var liaison: Liaison,
    private val cleCommune: ByteArray,
    private val cotePc: Boolean = false,
    private val secours: String? = null,
    private val rejoindre: (suspend (billet: String) -> Ouverture)? = null,
) : LiaisonPair {
    private class Attendu(val numero: Int, val alea: ByteArray)

    private val acces = Mutex()
    private val fin = CompletableDeferred<Unit>()
    /** Null pendant une coupure, jusqu'au renouvellement des clés. */
    private var canal: CanalChiffre? = CanalChiffre(cleCommune, cotePc)
    private var billet: String? = null
    private var attendu: Attendu? = null
    private var muette = false

    override suspend fun envoyer(message: MessageRecu) {
        val clair = if (message == DemanderRelais) null else Negociation.ecrire(message)
        // Le chiffrement et l'envoi vont ensemble : l'autre appareil attend les messages dans l'ordre.
        acces.withLock {
            val canal = canal ?: throw IOException("Liaison coupée")
            if (clair == null) return liaison.envoyer("""{"t":"relais"}""")
            val chiffre = try {
                canal.chiffrer(clair)
            } catch (e: VerificationException) {
                throw IOException("Liaison fermée", e)
            }
            liaison.envoyer(pair("""{"e":"c","d":"$chiffre"}"""))
        }
    }

    override suspend fun recevoir(): MessageRecu? {
        while (!fin.isCompleted) {
            val message = liaison.recevoir()
            if (message == null) {
                if (!revenir()) return null
                continue
            }
            muette = false
            val m = lire(message)
            val contenu = m["m"] as? JsonObject
            when (m.texte("t")) {
                "billet" -> billet = m.texte("b")
                "relais" -> Negociation.lireRelais(m)?.let { return it.copy(secours = lireSecours(m)) }
                "depart" -> suspendre(null)
                "retour" -> m.entier("n")?.let { proposerAlea(it) }
                "pair" -> if (contenu.texte("e") == "r") {
                    if (renouveler(contenu)) return Retablie
                } else {
                    // Chiffré avant la coupure, un message arrivé après n'est plus lisible.
                    val canal = canal ?: continue
                    try {
                        Negociation.lire(canal.dechiffrer(contenu.texte("d") ?: ""))?.let { return it }
                    } catch (_: VerificationException) {
                        terminer()
                    }
                }
            }
        }
        return null
    }

    /** Null avec un serveur plus ancien. */
    private fun lireSecours(m: JsonObject): Secours? {
        val jeton = m.texte("secours")?.takeIf(JETON::matches) ?: return null
        return secours?.let { Secours(it, jeton) }
    }

    /** Force un retour : à appeler quand le téléphone change de réseau. */
    fun relancer() = liaison.couper()

    override suspend fun terminer() {
        if (!fin.complete(Unit)) return
        acces.withLock {
            canal = null
            attendu = null
            clore(liaison)
        }
    }

    /** Renvoie false si le retour est impossible ou refusé. */
    private suspend fun revenir(): Boolean {
        suspendre(null)
        val billet = billet ?: return false
        val rejoindre = rejoindre ?: return false
        return withTimeoutOrNull(DUREE_RETOUR_MS) {
            // Un serveur qui accepte puis coupe aussitôt n'est pas sollicité en boucle.
            if (muette) patienter()
            while (!fin.isCompleted) {
                val ouverture = try {
                    withTimeoutOrNull(DUREE_ESSAI_MS) { rejoindre(billet) }
                } catch (_: IOException) {
                    null
                }
                if (ouverture is Ouverture.Ouverte) return@withTimeoutOrNull installer(ouverture.liaison)
                if (ouverture is Ouverture.Refusee && ouverture.statut == INCONNU) return@withTimeoutOrNull false
                patienter()
            }
            false
        } ?: false
    }

    private suspend fun patienter() = withTimeoutOrNull(PAUSE_MS) { fin.await() }

    private suspend fun installer(nouvelle: Liaison): Boolean = acces.withLock {
        if (fin.isCompleted) {
            clore(nouvelle)
            return false
        }
        liaison.fermer()
        liaison = nouvelle
        muette = true
        true
    }

    private suspend fun clore(liaison: Liaison) {
        try {
            liaison.envoyer("""{"t":"fin"}""")
        } catch (_: IOException) {
            // Le serveur efface la salle après 90 secondes d'absence.
        }
        liaison.fermer()
    }

    private suspend fun suspendre(attendu: Attendu?) = acces.withLock {
        canal = null
        this.attendu = attendu
    }

    private suspend fun proposerAlea(numero: Int) {
        val alea = ByteArray(TAILLE_ALEA).also(SecureRandom()::nextBytes)
        suspendre(Attendu(numero, alea))
        try {
            liaison.envoyer(pair("""{"e":"r","n":$numero,"a":"${Base64.getEncoder().encodeToString(alea)}"}"""))
        } catch (_: IOException) {
            // La réception constate la perte.
        }
    }

    /** Un aléa ne sert qu'une fois : répété, il ferait resservir une clé. */
    private suspend fun renouveler(m: JsonObject?): Boolean {
        val attendu = attendu?.takeIf { it.numero == m.entier("n") } ?: return false
        val alea = try {
            Base64.getDecoder().decode(m.texte("a") ?: "")
        } catch (_: IllegalArgumentException) {
            return false
        }
        if (alea.size != TAILLE_ALEA) return false
        return acces.withLock {
            if (fin.isCompleted) return false
            this.attendu = null
            canal = if (cotePc) CanalChiffre.renouveler(cleCommune, attendu.alea, alea, cotePc) else CanalChiffre.renouveler(cleCommune, alea, attendu.alea, cotePc)
            true
        }
    }

    private companion object {
        const val TAILLE_ALEA = 32
        const val DUREE_RETOUR_MS = 60_000L
        const val DUREE_ESSAI_MS = 10_000L
        const val PAUSE_MS = 2_000L
        const val INCONNU = 404
        val JETON = Regex("[0-9a-f]{64}")
    }
}
