package depano.verification

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

class VerificationTest {
    private val secret = "854b0d35f5461c6857a708c40f054338ffa7c5d84bbec6e19ca253d18bf994fa"

    private fun paire(secretPc: String = secret) =
        Verification(Verification.AIDANT, Verification.PC, secret) to
            Verification(Verification.PC, Verification.AIDANT, secretPc)

    private fun premierTour(aidant: Verification, pc: Verification) {
        pc.recevoirTour1(aidant.tour1())
        aidant.recevoirTour1(pc.tour1())
    }

    private fun deuxPremiersTours(aidant: Verification, pc: Verification) {
        premierTour(aidant, pc)
        pc.recevoirTour2(aidant.tour2())
        aidant.recevoirTour2(pc.tour2())
    }

    private fun refuse(action: () -> Unit) { assertFailsWith<VerificationException> { action() } }

    @Test
    fun meme_secret() {
        val (aidant, pc) = paire()
        deuxPremiersTours(aidant, pc)
        pc.recevoirTour3(aidant.tour3())
        aidant.recevoirTour3(pc.tour3())
        assertEquals(384, aidant.cleCommune().size)
        assertContentEquals(pc.cleCommune(), aidant.cleCommune())
    }

    @Test
    fun secret_different() {
        val (aidant, pc) = paire(secret.replace('8', '9'))
        deuxPremiersTours(aidant, pc)
        refuse { aidant.recevoirTour3(pc.tour3()) }
        refuse { aidant.cleCommune() }
        refuse { aidant.tour3() }
    }

    @Test
    fun message_renvoye_a_son_auteur() {
        paire().let { (aidant, _) -> refuse { aidant.recevoirTour1(aidant.tour1()) } }
        paire().let { (aidant, pc) ->
            premierTour(aidant, pc)
            refuse { aidant.recevoirTour2(aidant.tour2()) }
        }
        paire().let { (aidant, pc) ->
            deuxPremiersTours(aidant, pc)
            refuse { aidant.recevoirTour3(aidant.tour3()) }
        }
    }

    @Test
    fun champ_modifie_ou_absent() {
        val valeurs = listOf<JsonElement?>(
            null, JsonPrimitive("2"), JsonPrimitive("0"), JsonPrimitive("pas un nombre"),
            JsonArray(listOf(JsonPrimitive("2"))), JsonArray(listOf(JsonPrimitive("2"), JsonPrimitive("3"))),
        )
        fun modifier(message: String, champ: String, valeur: JsonElement?): String {
            val json = Json.parseToJsonElement(message).jsonObject
            assertTrue(champ in json, champ)
            return JsonObject(if (valeur == null) json - champ else json + (champ to valeur)).toString()
        }
        for (valeur in valeurs) {
            for (champ in listOf("gx1", "gx2", "k1", "k2")) {
                val (aidant, pc) = paire()
                refuse { aidant.recevoirTour1(modifier(pc.tour1(), champ, valeur)) }
            }
            for (champ in listOf("a", "k")) {
                val (aidant, pc) = paire()
                premierTour(aidant, pc)
                refuse { aidant.recevoirTour2(modifier(pc.tour2(), champ, valeur)) }
            }
            val (aidant, pc) = paire()
            deuxPremiersTours(aidant, pc)
            refuse { aidant.recevoirTour3(modifier(pc.tour3(), "t", valeur)) }
        }
    }

    @Test
    fun message_illisible() {
        for (message in listOf("", "null", "[]")) refuse { paire().first.recevoirTour1(message) }
    }

    @Test
    fun tour_dans_le_desordre() {
        val (aidant, pc) = paire()
        premierTour(aidant, pc)
        val tour2 = pc.tour2()
        refuse { paire().first.recevoirTour2(tour2) }
        refuse { paire().first.tour2() }
    }

    @Test
    fun cle_avant_confirmation() {
        val (aidant, pc) = paire()
        deuxPremiersTours(aidant, pc)
        refuse { aidant.cleCommune() }
    }
}
