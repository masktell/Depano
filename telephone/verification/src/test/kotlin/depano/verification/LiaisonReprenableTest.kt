package depano.verification

import java.io.IOException
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@OptIn(ExperimentalCoroutinesApi::class)
class LiaisonReprenableTest {
    private class LiaisonFictive : Liaison {
        val versTelephone = Channel<String>(Channel.UNLIMITED)
        val duTelephone = Channel<String>(Channel.UNLIMITED)
        var fermee = false
        override val motifFermeture: Int? = null
        override suspend fun envoyer(message: String) = duTelephone.send(message)
        override suspend fun recevoir(): String? = versTelephone.receiveCatching().getOrNull()
        override fun fermer() {
            fermee = true
            versTelephone.close()
        }
        override fun couper() = fermer()
        fun donner(message: String) { versTelephone.trySend(message) }
        suspend fun message(): JsonObject = Json.parseToJsonElement(duTelephone.receive()).jsonObject
        suspend fun pair(): JsonObject = message().getValue("m").jsonObject
    }

    private val cle = ByteArray(32) { it.toByte() }
    private val aleaPc = ByteArray(32) { 7 }
    private val premiere = LiaisonFictive()
    private val seconde = LiaisonFictive()
    private var rejoindre: () -> Ouverture = { Ouverture.Ouverte(seconde) }
    private var essais = 0
    private var pc = CanalChiffre(cle, cotePc = true)
    private val liaison = LiaisonReprenable(premiere, cle) { billet ->
        assertEquals("b1", billet)
        essais++
        rejoindre()
    }.also { premiere.donner("""{"t":"billet","b":"b1"}""") }

    private fun LiaisonFictive.donnerChiffre(clair: String) =
        donner("""{"t":"pair","m":{"e":"c","d":"${pc.chiffrer(clair.toByteArray())}"}}""")
    private fun LiaisonFictive.donnerAlea(n: Int = 1) =
        donner("""{"t":"pair","m":{"e":"r","n":$n,"a":"${Base64.getEncoder().encodeToString(aleaPc)}"}}""")

    private suspend fun revenir(l: LiaisonFictive) {
        l.donner("""{"t":"retour","n":1}""")
        l.donnerAlea()
        assertEquals(Retablie, liaison.recevoir())
        val alea = Base64.getDecoder().decode(l.pair().getValue("a").jsonPrimitive.content)
        pc = CanalChiffre.renouveler(cle, aleaPc, alea, cotePc = true)
    }

    @Test
    fun reprise_transparente() = runTest {
        premiere.versTelephone.close()
        revenir(seconde)
        seconde.donnerChiffre("""{"k":"offre","sdp":"x","n":2}""")
        assertEquals(Offre("x", 2), liaison.recevoir())
        liaison.envoyer(Reprendre(1))
        assertEquals("""{"k":"reprendre","n":1}""", pc.dechiffrer(seconde.pair().getValue("d").jsonPrimitive.content).decodeToString())
    }

    @Test
    fun deux_retours_rapproches() = runTest {
        premiere.donner("""{"t":"retour","n":1}""")
        premiere.donner("""{"t":"retour","n":2}""")
        premiere.donnerAlea(1)
        premiere.donnerAlea(2)
        assertEquals(Retablie, liaison.recevoir())
        premiere.pair()
        val alea = Base64.getDecoder().decode(premiere.pair().getValue("a").jsonPrimitive.content)
        pc = CanalChiffre.renouveler(cle, aleaPc, alea, cotePc = true)
        premiere.donnerAlea(2)
        premiere.donnerChiffre("""{"k":"fin"}""")
        assertEquals(Fin, liaison.recevoir())
    }

    @Test
    fun ancien_message_rejoue() = runTest {
        val ancien = pc.chiffrer("""{"k":"fin"}""".toByteArray())
        revenir(premiere)
        premiere.donner("""{"t":"pair","m":{"e":"c","d":"$ancien"}}""")
        assertNull(liaison.recevoir())
        assertTrue(premiere.fermee)
        assertEquals(0, essais)
    }

    @Test
    fun message_entre_retour_et_alea() = runTest {
        premiere.donner("""{"t":"retour","n":1}""")
        premiere.donnerChiffre("""{"k":"fin"}""")
        premiere.donner("""{"t":"pair","m":{"e":"r","n":1,"a":"AAAA"}}""")
        premiere.donnerAlea()
        assertEquals(Retablie, liaison.recevoir())
    }

    @Test
    fun essais_de_retour() = runTest {
        for (echec in listOf<() -> Ouverture>({ throw IOException() }, { Ouverture.Refusee(429) })) {
            val liaison = LiaisonReprenable(LiaisonFictive().apply {
                donner("""{"t":"billet","b":"b1"}""")
                versTelephone.close()
            }, cle) { essais++; echec() }
            essais = 0
            val debut = testScheduler.currentTime
            assertNull(liaison.recevoir())
            assertEquals(60_000, testScheduler.currentTime - debut)
            assertTrue(essais in 30..31, "$essais essais")
        }
    }

    @Test
    fun retours_aussitot_coupes() = runTest {
        rejoindre = {
            check(essais < 100)
            Ouverture.Ouverte(LiaisonFictive().apply { versTelephone.close() })
        }
        premiere.versTelephone.close()
        val reception = async { liaison.recevoir() }
        delay(20_000)
        assertTrue(essais in 10..12, "$essais essais")
        liaison.terminer()
        assertNull(reception.await())
    }

    @Test
    fun retour_refuse() = runTest {
        rejoindre = { Ouverture.Refusee(404) }
        premiere.versTelephone.close()
        assertNull(liaison.recevoir())
        assertEquals(1, essais)
    }

    @Test
    fun terminer_pendant_une_coupure() = runTest {
        rejoindre = { throw IOException() }
        premiere.versTelephone.close()
        val reception = async { liaison.recevoir() }
        delay(5_000)
        val avant = essais
        liaison.terminer()
        assertNull(reception.await())
        delay(10_000)
        assertEquals(avant, essais)
    }

    @Test
    fun fin_signalee_au_serveur() = runTest {
        val reception = async { liaison.recevoir() }
        runCurrent()
        liaison.terminer()
        assertEquals("fin", premiere.message().getValue("t").jsonPrimitive.content)
        assertNull(reception.await())
        assertEquals(0, essais)
    }

    @Test
    fun envoi_pendant_une_coupure() = runTest {
        for (evenement in listOf("""{"t":"depart"}""", """{"t":"retour","n":1}""")) {
            val l = LiaisonFictive().apply { donner(evenement) }
            val liaison = LiaisonReprenable(l, cle) { throw IOException() }
            val reception = async { liaison.recevoir() }
            runCurrent()
            assertFailsWith<IOException> { liaison.envoyer(Fin) }
            reception.cancel()
        }
    }

    @Test
    fun relancer_force_le_retour() = runTest {
        val reception = async { liaison.recevoir() }
        runCurrent()
        liaison.relancer()
        seconde.donner("""{"t":"relais","iceServers":[]}""")
        assertEquals(Relais(emptyList()), reception.await())
        assertEquals(1, essais)
    }
}
