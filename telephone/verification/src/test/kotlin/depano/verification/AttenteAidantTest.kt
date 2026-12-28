package depano.verification

import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Le téléphone aidé face au vrai code de l'aidant, à travers un serveur réduit à l'essentiel. */
class AttenteAidantTest {
    private class Bout(private val sortie: Channel<String>, private val entree: Channel<String>) : Liaison {
        val envoyes = mutableListOf<String>()
        var fermee = false
        override var motifFermeture: Int? = null
        override suspend fun envoyer(message: String) {
            if (fermee) throw IOException("Liaison perdue")
            envoyes += message
            if (message.startsWith("""{"t":"pair"""")) sortie.trySend(message)
        }
        override suspend fun recevoir(): String? = entree.receiveCatching().getOrNull()
        override fun fermer() {
            fermee = true
            entree.close()
            sortie.close()
        }
        override fun couper() = fermer()
    }

    private val versAide = Channel<String>(Channel.UNLIMITED)
    private val versAidant = Channel<String>(Channel.UNLIMITED)
    private val aide = Bout(versAidant, versAide)
    private val telephone = Bout(versAide, versAidant)
    private val motDePasse = MotDePasseAidant.creer("Clé d'été")
    private val code = CompletableDeferred<String>()

    private fun attente(dureeCodeMs: Long = 60_000) = AttenteAidant(aide, motDePasse, dureeCodeMs = dureeCodeMs, attenteServeurMs = 2_000)

    private val aidant = LiaisonAidant(ouvrir = {
        versAide.trySend("""{"t":"arrivee"}""")
        Ouverture.Ouverte(telephone)
    })

    private fun donnerCode(valeur: String = "482915") = versAide.trySend("""{"t":"code","code":"$valeur"}""")

    private fun essai(action: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) = runBlocking { withTimeout(60_000) { action() } }

    @Test
    fun bon_mot_de_passe_puis_messages_dans_les_deux_sens() = essai {
        donnerCode()
        val attendue = async { attente().attendre(code::complete) }
        assertEquals("482915", code.await())
        val cote = assertIs<Resultat.Verifiee>(aidant.connecter("https://depano.test", "482915", "Clé d'été")).liaison
        val ici = attendue.await()
        assertTrue("""{"t":"verifie"}""" in aide.envoyes)
        ici.envoyer(Offre("écran", 1))
        assertEquals(Offre("écran", 1), cote.recevoir())
        cote.envoyer(Reponse("vu", 1))
        assertEquals(Reponse("vu", 1), ici.recevoir())
    }

    @Test
    fun trois_erreurs_mettent_fin_au_code() = essai {
        donnerCode()
        val attendue = async { runCatching { attente().attendre(code::complete) } }
        for (reste in listOf(2, 1, 0)) {
            assertEquals(Resultat.MotDePasseErrone(reste), aidant.connecter("https://depano.test", "482915", "faux"))
        }
        assertEquals(MotifFin.TROP_D_ERREURS, assertIs<FinDuCodeException>(attendue.await().exceptionOrNull()).motif)
        assertTrue(aide.fermee)
    }

    @Test
    fun une_erreur_puis_le_bon_mot_de_passe() = essai {
        donnerCode()
        val attendue = async { attente().attendre(code::complete) }
        assertEquals(Resultat.MotDePasseErrone(2), aidant.connecter("https://depano.test", "482915", "faux"))
        assertIs<Resultat.Verifiee>(aidant.connecter("https://depano.test", "482915", "Clé d'été"))
        attendue.await()
    }

    @Test
    fun le_code_expire() = essai {
        donnerCode()
        val e = assertFailsWith<FinDuCodeException> { attente(dureeCodeMs = 100).attendre(code::complete) }
        assertEquals(MotifFin.EXPIRE, e.motif)
        assertTrue(aide.fermee)
    }

    @Test
    fun serveur_muet_ou_code_mal_forme() = essai {
        assertEquals(MotifFin.SERVEUR_INJOIGNABLE, assertFailsWith<FinDuCodeException> { attente().attendre {} }.motif)
        assertTrue(aide.fermee)
    }

    @Test
    fun un_code_mal_forme_est_refuse() = essai {
        donnerCode("48291a")
        assertEquals(MotifFin.SERVEUR_INJOIGNABLE, assertFailsWith<FinDuCodeException> { attente().attendre {} }.motif)
    }

    @Test
    fun un_message_hors_d_ordre_compte_comme_un_essai() = essai {
        donnerCode()
        versAide.trySend("""{"t":"arrivee"}""")
        repeat(3) { versAide.trySend("""{"t":"pair","m":{"e":"tour3","t":"0"}}""") }
        assertEquals(MotifFin.TROP_D_ERREURS, assertFailsWith<FinDuCodeException> { attente().attendre {} }.motif)
    }

    @Test
    fun le_mot_de_passe_garde_se_relit() {
        val relu = MotDePasseAidant.lire(motDePasse.ecrire())
        assertContentEquals(motDePasse.sel, relu?.sel)
        assertEquals(motDePasse.secret("482915"), relu?.secret("482915"))
        assertEquals(null, MotDePasseAidant.lire("illisible"))
        assertEquals(listOf(true, false), listOf("Clé d'été", "Cle d'ete").map(motDePasse::correspond))
    }
}
