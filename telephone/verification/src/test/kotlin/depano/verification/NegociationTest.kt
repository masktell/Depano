package depano.verification

import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class NegociationTest {
    private class LiaisonFictive : Liaison {
        val versTelephone = Channel<String>(Channel.UNLIMITED)
        val duTelephone = Channel<String>(Channel.UNLIMITED)
        var fermee = false
        override val motifFermeture: Int? = null
        override suspend fun envoyer(message: String) = duTelephone.send(message)
        override suspend fun recevoir(): String? = versTelephone.receiveCatching().getOrNull()
        override fun fermer() { fermee = true }
        override fun couper() = fermer()
    }

    private val cle = ByteArray(32) { it.toByte() }
    private val fictive = LiaisonFictive()
    private val pc = CanalChiffre(cle, cotePc = true)
    private val liaison = LiaisonReprenable(fictive, cle, secours = "https://depano.test/secours/aidant/123456")

    private fun donner(message: String) { fictive.versTelephone.trySend(message) }
    private fun donnerChiffre(clair: String) =
        donner("""{"t":"pair","m":{"e":"c","d":"${pc.chiffrer(clair.toByteArray())}"}}""")
    private suspend fun recevoir() = withTimeout(10_000) { liaison.recevoir() }
    private suspend fun envoye(): String {
        val message = Json.parseToJsonElement(withTimeout(10_000) { fictive.duTelephone.receive() }).jsonObject
        return pc.dechiffrer(message.getValue("m").jsonObject.getValue("d").jsonPrimitive.content).decodeToString()
    }

    @Test
    fun aller_retour_de_chaque_message() = runBlocking {
        val messages = listOf(
            Offre("v=0\r\nété") to """{"k":"offre","sdp":"v=0\r\nété","n":1}""",
            Offre("v=0", 2) to """{"k":"offre","sdp":"v=0","n":2}""",
            Reprendre(2) to """{"k":"reprendre","n":2}""",
            Reponse("v=0\r\n") to """{"k":"reponse","sdp":"v=0\r\n","n":1}""",
            Candidat("candidate:1 1 udp", "0", 0) to """{"k":"candidat","c":"candidate:1 1 udp","mid":"0","i":0,"n":1}""",
            Candidat("candidate:2", null, 1) to """{"k":"candidat","c":"candidate:2","i":1,"n":1}""",
            Fin to """{"k":"fin"}""",
        )
        for ((message, json) in messages) {
            donnerChiffre(json)
            assertEquals(message, recevoir())
            liaison.envoyer(message)
            assertEquals(Json.parseToJsonElement(json), Json.parseToJsonElement(envoye()))
        }
    }

    @Test
    fun relais_du_serveur() = runBlocking {
        donner(
            """{"t":"relais","iceServers":[
              {"urls":["stun:a:3478","http://b","turn:c:3478?transport=udp"],"username":"u","credential":"p"},
              {"urls":"turns:d:443"},{"urls":["file:e"]},{"urls":5},7]}""",
        )
        assertEquals(
            Relais(
                listOf(
                    ServeurIce(listOf("stun:a:3478", "turn:c:3478?transport=udp"), "u", "p"),
                    ServeurIce(listOf("turns:d:443"), null, null),
                ),
            ),
            assertIs<Relais>(recevoir()),
        )
    }

    @Test
    fun secours_annonce_par_le_serveur() = runBlocking {
        val jeton = "a".repeat(64)
        donner("""{"t":"relais","iceServers":[],"secours":"$jeton"}""")
        assertEquals(Relais(emptyList(), Secours("https://depano.test/secours/aidant/123456", jeton)), assertIs<Relais>(recevoir()))
    }

    /** Un serveur plus ancien ne propose pas de secours. */
    @Test
    fun secours_absent_ou_illisible() = runBlocking {
        for (champ in listOf("", ""","secours":5""", ""","secours":"abc"""", ""","secours":"${"a".repeat(64)}\\n"""")) {
            donner("""{"t":"relais","iceServers":[]$champ}""")
            assertEquals(Relais(emptyList()), assertIs<Relais>(recevoir()))
        }
    }

    @Test
    fun offre_en_clair_refusee() = runBlocking {
        donner("""{"k":"offre","sdp":"x"}""")
        donner("""{"t":"offre","sdp":"x"}""")
        donner("""{"t":"relais"}""")
        donnerChiffre("""{"k":"fin"}""")
        assertEquals(Fin, recevoir())
    }

    @Test
    fun message_chiffre_inconnu() = runBlocking {
        val inconnus = listOf(
            """{"k":"inconnu"}""", """{"k":"offre"}""", """{"k":"offre","sdp":5}""",
            """{"k":"candidat","c":"x","i":"0"}""", """{"k":"candidat","c":"x","i":1e20}""", "[]", "pas du JSON",
        )
        inconnus.forEach(::donnerChiffre)
        donnerChiffre("""{"k":"fin"}""")
        assertEquals(Fin, recevoir())
        assertTrue(!fictive.fermee)
    }

    @Test
    fun message_non_dechiffrable() = runBlocking<Unit> {
        donner("""{"t":"pair","m":{"e":"c","d":"AAAA"}}""")
        assertNull(recevoir())
        assertTrue(fictive.fermee)
        assertFailsWith<IOException> { liaison.envoyer(Fin) }
    }

    @Test
    fun message_de_plus_de_11_kio() = runBlocking {
        assertFailsWith<IllegalArgumentException> { liaison.envoyer(Offre("a".repeat(11 * 1024))) }
        assertTrue(fictive.duTelephone.tryReceive().isFailure)
        liaison.envoyer(Offre("a".repeat(11 * 1024 - 30)))
        assertNotNull(envoye())
        Unit
    }

    @Test
    fun liaison_fermee() = runBlocking {
        fictive.versTelephone.close()
        assertNull(recevoir())
    }
}
