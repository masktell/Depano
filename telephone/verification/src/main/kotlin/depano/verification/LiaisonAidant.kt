package depano.verification

import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

sealed interface Resultat {
    data class Verifiee(val liaison: LiaisonReprenable) : Resultat
    data class MotDePasseErrone(val reste: Int) : Resultat

    /** Code inconnu, expiré ou déjà utilisé. */
    data object CodeInconnu : Resultat
    data object Occupe : Resultat
    data object TropDeDemandes : Resultat
    data object Injoignable : Resultat

    /** L'appareil d'en face n'a pas prouvé qu'il connaît le mot de passe. */
    data object PcNonReconnu : Resultat
}

/**
 * Rejoint un PC avec son code. Après un mot de passe erroné, la liaison reste ouverte pour un
 * nouvel essai avec le même code.
 */
class LiaisonAidant(
    private val rejoindre: suspend (adresse: String, billet: String) -> Ouverture = LiaisonOkHttp::rejoindre,
    private val ouvrir: suspend (adresse: String) -> Ouverture = LiaisonOkHttp::ouvrir,
) {
    private class EnAttente(val code: String, val liaison: Liaison, val sel: ByteArray)

    private var enAttente: EnAttente? = null

    /** [serveur] est une adresse https://, sans barre oblique finale. */
    suspend fun connecter(serveur: String, code: String, motDePasse: String): Resultat {
        val reprise = enAttente?.code == code
        val resultat = essayer(serveur, code, motDePasse)
        // La liaison gardée a pu se perdre pendant la ressaisie : une nouvelle est ouverte, une fois.
        return if (reprise && resultat == Resultat.Injoignable) essayer(serveur, code, motDePasse) else resultat
    }

    /** Abandonne la ressaisie du mot de passe : le code est libéré pour un autre téléphone. */
    fun fermer() {
        enAttente?.liaison?.fermer()
        enAttente = null
    }

    private suspend fun essayer(serveur: String, code: String, motDePasse: String): Resultat {
        var liaison: Liaison? = null
        var garder = false
        try {
            val adresse = "$serveur/aidant/$code"
            val attente = enAttente?.takeIf { it.code == code }
            if (attente == null) enAttente?.liaison?.fermer()
            enAttente = null
            liaison = attente?.liaison ?: when (val o = ouvrir(adresse)) {
                is Ouverture.Ouverte -> o.liaison
                is Ouverture.Refusee -> return refus(o.statut)
            }
            val sel = attente?.sel ?: lireSel(suivant(liaison, "sel"))
            val resultat = verifier(liaison, code, sel, motDePasse, "$serveur/secours/aidant/$code") { billet -> rejoindre(adresse, billet) }
            if (resultat is Resultat.MotDePasseErrone && resultat.reste > 0) enAttente = EnAttente(code, liaison, sel)
            garder = enAttente != null || resultat is Resultat.Verifiee
            return resultat
        } catch (e: Refus) {
            return e.resultat
        } catch (_: VerificationException) {
            return Resultat.PcNonReconnu
        } catch (_: IOException) {
            return liaison?.let(::motifPerte) ?: Resultat.Injoignable
        } finally {
            if (!garder) liaison?.fermer()
        }
    }

    private suspend fun verifier(
        liaison: Liaison, code: String, sel: ByteArray, motDePasse: String, secours: String, revenir: suspend (String) -> Ouverture,
    ): Resultat {
        // Calculs longs, hors du fil de l'interface.
        suspend fun <T> calculer(action: () -> T) = withContext(Dispatchers.Default) { action() }
        try {
            val v = calculer {
                Verification(Verification.AIDANT, Verification.PC, MotDePasse.secret(MotDePasse.deriver(motDePasse, sel), code))
            }
            liaison.envoyer(pair(v.tour1()))
            suivant(liaison, "tour1").let { m -> calculer { v.recevoirTour1(m.toString()) } }
            liaison.envoyer(pair(v.tour2()))
            suivant(liaison, "tour2").let { m -> calculer { v.recevoirTour2(m.toString()) } }
            liaison.envoyer(pair(v.tour3()))
            suivant(liaison, "tour3").let { m -> calculer { v.recevoirTour3(m.toString()) } }
            return Resultat.Verifiee(LiaisonReprenable(liaison, v.cleCommune(), rejoindre = revenir, secours = secours))
        } catch (e: Refus) {
            return e.resultat
        }
    }

    private class Refus(val resultat: Resultat) : Exception()

    /** Attend le message [attendu] du PC, 30 secondes au plus. */
    private suspend fun suivant(liaison: Liaison, attendu: String): JsonObject {
        val recu = withTimeoutOrNull(ATTENTE_MS) { Recu(liaison.recevoir()) } ?: throw Refus(Resultat.Injoignable)
        if (recu.message == null) throw Refus(motifPerte(liaison))
        val m = lire(recu.message)["m"] as? JsonObject
        val reste = m.entier("reste")
        return when {
            m.texte("e") == attendu -> m!!
            m.texte("e") == "refus" && reste != null -> throw Refus(Resultat.MotDePasseErrone(reste))
            else -> throw VerificationException("Message inattendu")
        }
    }

    /** Un code expiré ou un PC parti demandent un nouveau code, pas une vérification du réseau. */
    private fun motifPerte(liaison: Liaison): Resultat =
        if (liaison.motifFermeture in listOf(PC_PARTI, CODE_EXPIRE)) Resultat.CodeInconnu else Resultat.Injoignable

    private class Recu(val message: String?)

    private fun lireSel(m: JsonObject): ByteArray {
        val sel = try {
            Base64.getDecoder().decode(m.texte("sel") ?: "")
        } catch (e: IllegalArgumentException) {
            throw VerificationException("Sel illisible", e)
        }
        if (sel.size != TAILLE_SEL) throw VerificationException("Sel de taille inattendue")
        return sel
    }

    private fun refus(statut: Int) = when (statut) {
        404 -> Resultat.CodeInconnu
        409 -> Resultat.Occupe
        429 -> Resultat.TropDeDemandes
        else -> Resultat.Injoignable
    }

    private companion object {
        const val ATTENTE_MS = 30_000L
        const val TAILLE_SEL = 16
        const val PC_PARTI = 4003
        const val CODE_EXPIRE = 4004
    }
}

internal fun pair(m: String) = """{"t":"pair","m":$m}"""

/** Un message illisible donne un objet vide. */
internal fun lire(message: String): JsonObject = try {
    Json.parseToJsonElement(message) as? JsonObject
} catch (_: IllegalArgumentException) {
    null
} ?: JsonObject(emptyMap())

internal fun JsonObject?.texte(champ: String): String? = (this?.get(champ) as? JsonPrimitive)?.takeIf { it.isString }?.content
internal fun JsonObject?.entier(champ: String): Int? = (this?.get(champ) as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
