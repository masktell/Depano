package depano.aide

import depano.verification.AppareilTelephone
import depano.verification.DemanderRelais
import depano.verification.Fin
import depano.verification.LiaisonPair
import depano.verification.MessageRecu
import depano.verification.Negociation
import depano.verification.Offre
import depano.verification.Reponse
import depano.verification.Retablie
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class SeanceAideeTest {
    private class Liaison : LiaisonPair {
        val recus = Channel<MessageRecu>(Channel.UNLIMITED)
        val envoyes = mutableListOf<MessageRecu>()
        var coupee = false
        var terminee = false
        override suspend fun envoyer(message: MessageRecu) {
            if (coupee) throw IOException("Liaison coupée")
            envoyes += message
        }
        override suspend fun recevoir(): MessageRecu? = recus.receiveCatching().getOrNull()
        override suspend fun terminer() { terminee = true }
    }

    private class Connexion(val numero: Int, val messages: ReceiveChannel<MessageRecu>) : ConnexionAidee {
        override val etablie = CompletableDeferred<Unit>()
        override val fin = CompletableDeferred<FinAide>()
        var fermee = false
        override fun fermer() { fermee = true }
    }

    private val liaison = Liaison()
    private val connexions = mutableListOf<Connexion>()
    private val coupures = mutableListOf<Boolean>()
    private fun TestScope.seance() = SeanceAidee(liaison, { n, m -> Connexion(n, m).also(connexions::add) }, { coupures += it }, { currentTime })

    @Test
    fun l_aidant_termine() = runTest {
        val s = seance()
        val fin = async { s.executer() }
        runCurrent()
        connexions[0].etablie.complete(Unit)
        liaison.recus.trySend(Fin)
        assertEquals(FinAide.ARRETEE_PAR_L_AIDANT, fin.await())
        assertTrue(connexions[0].fermee && liaison.terminee)
        assertTrue(Fin !in liaison.envoyes)
    }

    @Test
    fun le_proche_arrete_et_l_aidant_est_prevenu() = runTest {
        val s = seance()
        val fin = async { s.executer() }
        runCurrent()
        s.arreter()
        assertEquals(FinAide.ARRETEE_ICI, fin.await())
        assertEquals(listOf<MessageRecu>(Fin), liaison.envoyes)
    }

    @Test
    fun une_premiere_connexion_impossible_termine_la_seance() = runTest {
        val s = seance()
        val fin = async { s.executer() }
        runCurrent()
        connexions[0].fin.complete(FinAide.CONNEXION_IMPOSSIBLE)
        assertEquals(FinAide.CONNEXION_IMPOSSIBLE, fin.await())
    }

    @Test
    fun une_coupure_est_reparee_par_une_nouvelle_connexion() = runTest {
        val s = seance()
        val fin = async { s.executer() }
        runCurrent()
        connexions[0].etablie.complete(Unit)
        runCurrent()
        connexions[0].fin.complete(FinAide.CONNEXION_PERDUE)
        runCurrent()
        assertEquals(listOf(1, 2), connexions.map { it.numero })
        assertEquals(listOf<MessageRecu>(DemanderRelais), liaison.envoyes)
        assertEquals(listOf(true), coupures)
        liaison.recus.trySend(Reponse("ici", 2))
        runCurrent()
        assertEquals(Reponse("ici", 2), connexions[1].messages.tryReceive().getOrNull())
        connexions[1].etablie.complete(Unit)
        runCurrent()
        assertEquals(listOf(true, false), coupures)
        // Le délai de la coupure ne court plus.
        advanceTimeBy(120_000)
        assertTrue(fin.isActive)
        s.arreter()
        fin.await()
    }

    @Test
    fun sans_serveur_elle_attend_son_retour() = runTest {
        val s = seance()
        val fin = async { s.executer() }
        runCurrent()
        connexions[0].etablie.complete(Unit)
        runCurrent()
        liaison.coupee = true
        connexions[0].fin.complete(FinAide.CONNEXION_PERDUE)
        advanceTimeBy(20_000)
        assertEquals(1, connexions.size)
        liaison.coupee = false
        liaison.recus.trySend(Retablie)
        runCurrent()
        assertEquals(2, connexions.size)
        s.arreter()
        fin.await()
    }

    @Test
    fun une_coupure_de_soixante_secondes_est_definitive() = runTest {
        val s = seance()
        val fin = async { s.executer() }
        runCurrent()
        connexions[0].etablie.complete(Unit)
        runCurrent()
        connexions[0].fin.complete(FinAide.CONNEXION_PERDUE)
        assertEquals(FinAide.CONNEXION_PERDUE, fin.await())
        assertEquals(60_000, currentTime)
        assertTrue(connexions.last().fermee)
    }

    @Test
    fun une_seance_etablie_survit_a_la_perte_du_serveur() = runTest {
        val s = seance()
        val fin = async { s.executer() }
        runCurrent()
        connexions[0].etablie.complete(Unit)
        liaison.recus.close()
        advanceTimeBy(300_000)
        assertTrue(fin.isActive)
        liaison.coupee = true
        connexions[0].fin.complete(FinAide.CONNEXION_PERDUE)
        assertEquals(FinAide.CONNEXION_PERDUE, fin.await())
        assertEquals(1, connexions.size)
    }

    @Test
    fun l_appareil_se_presente_comme_un_telephone() {
        val clair = Negociation.ecrire(AppareilTelephone)
        assertEquals(AppareilTelephone, Negociation.lire(clair))
        assertEquals(Offre("a"), Negociation.lire(Negociation.ecrire(Offre("a"))))
    }
}
