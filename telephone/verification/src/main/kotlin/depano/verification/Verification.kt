package depano.verification

import java.math.BigInteger
import java.security.SecureRandom
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.bouncycastle.crypto.agreement.jpake.JPAKEParticipant
import org.bouncycastle.crypto.agreement.jpake.JPAKEPrimeOrderGroups
import org.bouncycastle.crypto.agreement.jpake.JPAKERound1Payload
import org.bouncycastle.crypto.agreement.jpake.JPAKERound2Payload
import org.bouncycastle.crypto.agreement.jpake.JPAKERound3Payload
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.util.BigIntegers

/** Message refusé : invalide, hors d'ordre ou produit avec un autre secret. */
class VerificationException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Prouve à chaque appareil que l'autre connaît le même secret (J-PAKE avec confirmation de clé).
 * Un seul usage : après un refus, tout est refusé.
 */
class Verification(moi: String, private val autre: String, secret: String) {
    private val participant =
        JPAKEParticipant(moi, secret.toCharArray(), GROUPE, SHA256Digest(), SecureRandom())

    // Chaque message est préparé avant de lire celui de l'autre : Bouncy Castle impose cet ordre.
    private val tour1: String = participant.createRound1PayloadToSend().let { tour ->
        buildJsonObject {
            put("e", "tour1")
            put("gx1", ecrire(tour.gx1))
            put("gx2", ecrire(tour.gx2))
            put("k1", ecrire(tour.knowledgeProofForX1))
            put("k2", ecrire(tour.knowledgeProofForX2))
        }.toString()
    }
    private var tour2: String? = null
    private var tour3: String? = null
    private var cle: BigInteger? = null
    private var confirmee = false
    private var refusee = false

    fun tour1(): String = etape { tour1 }
    fun tour2(): String = etape { checkNotNull(tour2) { "Tour 1 non reçu" } }
    fun tour3(): String = etape { checkNotNull(tour3) { "Tour 2 non reçu" } }

    fun recevoirTour1(message: String) = recevoir(message) {
        participant.validateRound1PayloadReceived(
            JPAKERound1Payload(autre, entier(it["gx1"]), entier(it["gx2"]), preuve(it["k1"]), preuve(it["k2"])),
        )
        val tour = participant.createRound2PayloadToSend()
        tour2 = buildJsonObject {
            put("e", "tour2")
            put("a", ecrire(tour.a))
            put("k", ecrire(tour.knowledgeProofForX2s))
        }.toString()
    }

    fun recevoirTour2(message: String) = recevoir(message) {
        participant.validateRound2PayloadReceived(JPAKERound2Payload(autre, entier(it["a"]), preuve(it["k"])))
        cle = participant.calculateKeyingMaterial()
        val tour = participant.createRound3PayloadToSend(cle!!)
        tour3 = buildJsonObject {
            put("e", "tour3")
            put("t", ecrire(tour.macTag))
        }.toString()
    }

    fun recevoirTour3(message: String) = recevoir(message) {
        participant.validateRound3PayloadReceived(JPAKERound3Payload(autre, entier(it["t"])), cle!!)
        confirmee = true
    }

    /** Disponible seulement après la confirmation de l'autre appareil. */
    fun cleCommune(): ByteArray = etape {
        check(confirmee) { "Clé non confirmée" }
        BigIntegers.asUnsignedByteArray(TAILLE_CLE, cle!!)
    }

    private fun recevoir(message: String, lire: (JsonObject) -> Unit) =
        etape { lire(Json.parseToJsonElement(message).jsonObject) }

    /** Toute erreur, quelle qu'elle soit, met fin à la vérification. */
    private fun <T> etape(action: () -> T): T {
        if (refusee) throw VerificationException("Vérification déjà refusée")
        try {
            return action()
        } catch (e: Exception) {
            refusee = true
            throw VerificationException("Message refusé", e)
        }
    }

    companion object {
        const val PC = "depano-pc"
        const val AIDANT = "depano-aidant"

        private val GROUPE = JPAKEPrimeOrderGroups.NIST_3072
        private val TAILLE_CLE = (GROUPE.p.bitLength() + 7) / 8

        private fun ecrire(n: BigInteger) = n.toString(16)
        private fun ecrire(preuve: Array<BigInteger>) = JsonArray(preuve.map { JsonPrimitive(ecrire(it)) })
        private fun entier(n: JsonElement?) = BigInteger(n!!.jsonPrimitive.content, 16)
        private fun preuve(n: JsonElement?): Array<BigInteger> {
            val liste = n!!.jsonArray
            require(liste.size == 2) { "Preuve incomplète" }
            return arrayOf(entier(liste[0]), entier(liste[1]))
        }
    }
}
