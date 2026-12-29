package depano.verification

import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

enum class MotifFin { EXPIRE, TROP_D_ERREURS, SERVEUR_REFUSE, SERVEUR_INJOIGNABLE }

/** Le code affiché n'est plus utilisable, ou n'a pas pu être obtenu. */
class FinDuCodeException(val motif: MotifFin, cause: Throwable? = null) : Exception(motif.name, cause)

/**
 * Côté appareil aidé : affiche un code et attend l'aidant. La durée du code et le nombre d'essais sont
 * tenus ici, car le serveur n'est pas digne de confiance. [rejoindre] reçoit le code et le billet qui
 * permettent de revenir après une coupure.
 */
class AttenteAidant(
    private val liaison: Liaison,
    private val motDePasse: MotDePasseAidant,
    private val serveur: String? = null,
    private val rejoindre: (suspend (code: String, billet: String) -> Ouverture)? = null,
    private val dureeCodeMs: Long = 5 * 60_000L,
    private val attenteServeurMs: Long = 30_000L,
) {
    private var code = ""
    private var erreurs = 0
    private var verification: Verification? = null
    private var attendu = ""

    /** Lève [FinDuCodeException] quand le code ne peut plus servir. La liaison est alors fermée. */
    suspend fun attendre(afficherCode: (String) -> Unit): LiaisonReprenable {
        var verifiee: LiaisonReprenable? = null
        try {
            code = withTimeoutOrNull(attenteServeurMs) { recevoirCode() } ?: throw FinDuCodeException(MotifFin.SERVEUR_INJOIGNABLE)
            afficherCode(code)
            verifiee = withTimeoutOrNull(dureeCodeMs) { verifier() } ?: throw FinDuCodeException(MotifFin.EXPIRE)
            return verifiee
        } catch (e: IOException) {
            throw FinDuCodeException(MotifFin.SERVEUR_INJOIGNABLE, e)
        } finally {
            if (verifiee == null) liaison.fermer()
        }
    }

    private suspend fun recevoirCode(): String {
        val m = suivant()
        return m.texte("code")?.takeIf { m.texte("t") == "code" && SIX_CHIFFRES.matches(it) }
            ?: throw FinDuCodeException(MotifFin.SERVEUR_INJOIGNABLE)
    }

    private suspend fun verifier(): LiaisonReprenable {
        while (true) {
            val m = suivant()
            when (m.texte("t")) {
                "arrivee" -> {
                    recommencer()
                    val sel = Base64.getEncoder().encodeToString(motDePasse.sel)
                    liaison.envoyer(pair("""{"e":"sel","sel":"$sel","reste":${ESSAIS_MAXIMUM - erreurs}}"""))
                }
                "depart" -> verification = null
                "pair" -> verification?.let { v -> avancer(v, m["m"] as? JsonObject)?.let { return it } }
            }
        }
    }

    /** Traite un message de l'aidant. Tout message refusé compte comme un essai. */
    private suspend fun avancer(v: Verification, m: JsonObject?): LiaisonReprenable? {
        try {
            if (m == null || m.texte("e") != attendu) throw VerificationException("Message inattendu")
            val message = m.toString()
            when (attendu) {
                "tour1" -> liaison.envoyer(pair(calculer { v.recevoirTour1(message); v.tour1() })).also { attendu = "tour2" }
                "tour2" -> liaison.envoyer(pair(calculer { v.recevoirTour2(message); v.tour2() })).also { attendu = "tour3" }
                else -> {
                    // L'appareil aidé ne confirme qu'après avoir vérifié l'aidant, et jamais après l'expiration du code.
                    val cle = calculer { v.recevoirTour3(message); v.cleCommune() }
                    currentCoroutineContext().ensureActive()
                    liaison.envoyer(pair(v.tour3()))
                    liaison.envoyer("""{"t":"verifie"}""")
                    return LiaisonReprenable(
                        liaison, cle, cotePc = true, serveur?.let { "$it/secours/pc/$code" }, rejoindre?.let { revenir -> { billet -> revenir(code, billet) } },
                    )
                }
            }
        } catch (_: VerificationException) {
            erreurs++
            val reste = ESSAIS_MAXIMUM - erreurs
            liaison.envoyer(pair("""{"e":"refus","reste":$reste}"""))
            if (reste == 0) throw FinDuCodeException(MotifFin.TROP_D_ERREURS)
            recommencer()
        }
        return null
    }

    private suspend fun recommencer() {
        verification = calculer { Verification(Verification.PC, Verification.AIDANT, motDePasse.secret(code)) }
        attendu = "tour1"
    }

    private suspend fun suivant(): JsonObject = lire(
        liaison.recevoir() ?: throw FinDuCodeException(if (liaison.motifFermeture == CODE_EXPIRE) MotifFin.EXPIRE else MotifFin.SERVEUR_INJOIGNABLE),
    )

    /** Calculs longs, hors du fil de l'interface. */
    private suspend fun <T> calculer(action: () -> T) = withContext(Dispatchers.Default) { action() }

    companion object {
        private const val ESSAIS_MAXIMUM = 3
        private const val CODE_EXPIRE = 4004
        private val SIX_CHIFFRES = Regex("[0-9]{6}")

        /** Demande un code à [serveur], une adresse https:// sans barre oblique finale. */
        suspend fun ouvrir(serveur: String, motDePasse: MotDePasseAidant): AttenteAidant {
            val ouverture = try {
                withTimeoutOrNull(10_000) { LiaisonOkHttp.ouvrir("$serveur/pc") }
            } catch (e: IOException) {
                throw FinDuCodeException(MotifFin.SERVEUR_INJOIGNABLE, e)
            }
            return when (ouverture) {
                is Ouverture.Ouverte -> AttenteAidant(
                    ouverture.liaison, motDePasse, serveur = serveur,
                    rejoindre = { code, billet -> LiaisonOkHttp.rejoindre("$serveur/pc/$code", billet) },
                )
                // Un site répond à cette adresse, mais ce n'est pas un serveur de Dépano.
                is Ouverture.Refusee -> throw FinDuCodeException(
                    if (ouverture.statut in 200..499 && ouverture.statut != 429) MotifFin.SERVEUR_REFUSE else MotifFin.SERVEUR_INJOIGNABLE,
                )
                null -> throw FinDuCodeException(MotifFin.SERVEUR_INJOIGNABLE)
            }
        }
    }
}
