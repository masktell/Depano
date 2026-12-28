package depano.verification

import java.io.IOException
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val CODE = "482915"
private const val BON = "Clé d'été à Noël"
private const val MAUVAIS = "autre mot de passe"

class LiaisonAidantTest {
    /** Remplace le serveur : le test joue le serveur et le PC. */
    private class LiaisonFictive : Liaison {
        private val versTelephone = Channel<String>(Channel.UNLIMITED)
        private val duTelephone = Channel<String>(Channel.UNLIMITED)
        var fermee = false
        private var coupee = false
        override var motifFermeture: Int? = null

        override suspend fun envoyer(message: String) {
            if (coupee) throw IOException("Liaison perdue")
            duTelephone.send(message)
        }
        override suspend fun recevoir(): String? = versTelephone.receiveCatching().getOrNull()
        override fun fermer() { fermee = true }
        override fun couper() = fermer()

        fun donner(message: String) { versTelephone.trySend(message) }
        fun donnerPair(m: String) = donner("""{"t":"pair","m":$m}""")
        fun couper(motif: Int?) { motifFermeture = motif; coupee = true; versTelephone.close() }
        suspend fun pairDuTelephone(): JsonObject = withTimeout(20_000) {
            val message = Json.parseToJsonElement(duTelephone.receive()).jsonObject
            assertEquals("pair", message.getValue("t").jsonPrimitive.content)
            message.getValue("m").jsonObject
        }
    }

    private val sel = Vecteurs.octets("sel")
    private val selEncode = Base64.getEncoder().encodeToString(sel)
    private val secret = MotDePasse.secret(Vecteurs.octets("cle"), CODE)
    private val fictive = LiaisonFictive()
    private var ouvertures = 0
    private val aidant = LiaisonAidant { adresse ->
        assertEquals("https://depano.test/aidant/$CODE", adresse)
        ouvertures++
        Ouverture.Ouverte(fictive)
    }

    private suspend fun connecter(motDePasse: String) = aidant.connecter("https://depano.test", CODE, motDePasse)

    /** Joue le PC jusqu'à la confirmation du téléphone, reçue mais pas encore vérifiée. */
    private suspend fun jouerPc(): Pair<Verification, String> {
        val pc = Verification(Verification.PC, Verification.AIDANT, secret)
        pc.recevoirTour1(fictive.pairDuTelephone().toString())
        fictive.donnerPair(pc.tour1())
        pc.recevoirTour2(fictive.pairDuTelephone().toString())
        fictive.donnerPair(pc.tour2())
        return pc to fictive.pairDuTelephone().toString()
    }

    private fun donnerSel() = fictive.donnerPair("""{"e":"sel","sel":"$selEncode","reste":3}""")

    @Test
    fun verification_reussie() = runBlocking {
        donnerSel()
        val resultat = async { connecter(BON) }
        val (pc, tour3) = jouerPc()
        pc.recevoirTour3(tour3)
        fictive.donnerPair(pc.tour3())
        val liaison = assertIs<Resultat.Verifiee>(resultat.await()).liaison

        val canal = CanalChiffre(pc.cleCommune(), cotePc = true)
        liaison.envoyer(Reponse("Été"))
        val recu = fictive.pairDuTelephone()
        assertEquals("""{"k":"reponse","sdp":"Été","n":1}""", canal.dechiffrer(recu.getValue("d").jsonPrimitive.content).decodeToString())
        fictive.donnerPair("""{"e":"c","d":"${canal.chiffrer("""{"k":"offre","sdp":"Ça va","n":1}""".toByteArray())}"}""")
        assertEquals(Offre("Ça va"), liaison.recevoir())
    }

    @Test
    fun retour_avec_le_billet() = runBlocking {
        val seconde = LiaisonFictive()
        val aidant = LiaisonAidant(
            rejoindre = { adresse, billet ->
                assertEquals("https://depano.test/aidant/$CODE" to "b1", adresse to billet)
                Ouverture.Ouverte(seconde)
            },
            ouvrir = { Ouverture.Ouverte(fictive) },
        )
        donnerSel()
        val resultat = async { aidant.connecter("https://depano.test", CODE, BON) }
        val (pc, tour3) = jouerPc()
        pc.recevoirTour3(tour3)
        fictive.donnerPair(pc.tour3())
        val liaison = assertIs<Resultat.Verifiee>(resultat.await()).liaison
        fictive.donner("""{"t":"billet","b":"b1"}""")
        fictive.couper(null)
        seconde.donner("""{"t":"relais","iceServers":[]}""")
        assertEquals(Relais(emptyList()), withTimeout(10_000) { liaison.recevoir() })
    }

    @Test
    fun mot_de_passe_errone_puis_correct() = runBlocking {
        donnerSel()
        val premier = async { connecter(MAUVAIS) }
        jouerPc()
        fictive.donnerPair("""{"e":"refus","reste":2}""")
        assertEquals(Resultat.MotDePasseErrone(2), premier.await())

        val second = async { connecter(BON) }
        val (pc, tour3) = jouerPc()
        pc.recevoirTour3(tour3)
        fictive.donnerPair(pc.tour3())
        assertIs<Resultat.Verifiee>(second.await())
        assertEquals(1, ouvertures)
    }

    @Test
    fun aidant_ferme_pendant_la_ressaisie() = runBlocking {
        donnerSel()
        fictive.donnerPair("""{"e":"refus","reste":2}""")
        assertEquals(Resultat.MotDePasseErrone(2), connecter(MAUVAIS))
        aidant.fermer()
        assertTrue(fictive.fermee)
    }

    @Test
    fun code_expire_pendant_la_ressaisie() = runBlocking {
        donnerSel()
        fictive.donnerPair("""{"e":"refus","reste":2}""")
        assertEquals(Resultat.MotDePasseErrone(2), connecter(MAUVAIS))
        fictive.couper(4004)
        assertEquals(Resultat.CodeInconnu, connecter(BON))
        assertEquals(1, ouvertures)
    }

    @Test
    fun liaison_perdue_pendant_la_ressaisie_est_rouverte() = runBlocking {
        val liaisons = List(2) { LiaisonFictive() }
        var ouvertes = 0
        val aidant = LiaisonAidant { Ouverture.Ouverte(liaisons[ouvertes++]) }
        for ((i, liaison) in liaisons.withIndex()) {
            liaison.donnerPair("""{"e":"sel","sel":"$selEncode","reste":${3 - i}}""")
            liaison.donnerPair("""{"e":"refus","reste":${2 - i}}""")
        }
        assertEquals(Resultat.MotDePasseErrone(2), aidant.connecter("https://depano.test", CODE, MAUVAIS))
        liaisons[0].couper(null)
        assertEquals(Resultat.MotDePasseErrone(1), aidant.connecter("https://depano.test", CODE, MAUVAIS))
        assertTrue(liaisons[0].fermee)
    }

    @Test
    fun dernier_refus_ferme_la_liaison() = runBlocking {
        donnerSel()
        fictive.donnerPair("""{"e":"refus","reste":0}""")
        assertEquals(Resultat.MotDePasseErrone(0), connecter(MAUVAIS))
        assertTrue(fictive.fermee)
    }

    @Test
    fun faux_pc() = runBlocking {
        donnerSel()
        val resultat = async { connecter(MAUVAIS) }
        val (pc, _) = jouerPc()
        fictive.donnerPair(pc.tour3())
        assertEquals(Resultat.PcNonReconnu, resultat.await())
        assertTrue(fictive.fermee)
    }

    @Test
    fun message_du_pc_illisible() = runBlocking {
        for (message in listOf("""{"t":"pair","m":{"e":"sel","sel":"AAAA"}}""", """{"t":"pair","m":{"e":"tour1"}}""", "[]")) {
            val liaison = LiaisonFictive().apply { donner(message) }
            assertEquals(
                Resultat.PcNonReconnu,
                LiaisonAidant { Ouverture.Ouverte(liaison) }.connecter("https://depano.test", CODE, BON),
            )
        }
    }

    @Test
    fun entree_refusee_par_le_serveur() = runBlocking {
        val attendus = mapOf(
            404 to Resultat.CodeInconnu, 409 to Resultat.Occupe,
            429 to Resultat.TropDeDemandes, 500 to Resultat.Injoignable,
        )
        for ((statut, attendu) in attendus) {
            assertEquals(attendu, LiaisonAidant { Ouverture.Refusee(statut) }.connecter("https://depano.test", CODE, BON))
        }
        assertEquals(Resultat.Injoignable, LiaisonAidant { throw IOException() }.connecter("https://depano.test", CODE, BON))
    }

    @Test
    fun liaison_coupee() = runBlocking {
        for ((motif, attendu) in listOf(4004 to Resultat.CodeInconnu, 4003 to Resultat.CodeInconnu, null to Resultat.Injoignable)) {
            val liaison = LiaisonFictive().apply { couper(motif) }
            assertEquals(attendu, LiaisonAidant { Ouverture.Ouverte(liaison) }.connecter("https://depano.test", CODE, BON))
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun pc_muet() = runTest {
        assertEquals(Resultat.Injoignable, connecter(BON))
        assertEquals(30_000, testScheduler.currentTime)
        assertTrue(fictive.fermee)
    }
}
