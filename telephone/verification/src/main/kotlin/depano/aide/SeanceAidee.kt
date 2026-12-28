package depano.aide

import depano.verification.DemanderRelais
import depano.verification.Fin
import depano.verification.LiaisonPair
import depano.verification.MessageRecu
import depano.verification.Retablie
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class FinAide { ARRETEE_PAR_L_AIDANT, ARRETEE_ICI, CONNEXION_PERDUE, CONNEXION_IMPOSSIBLE }

/** Une connexion directe avec l'aidant. Commence dès sa création. */
interface ConnexionAidee {
    val etablie: Deferred<Unit>
    val fin: Deferred<FinAide>
    fun fermer()
}

/**
 * Séance côté appareil aidé, jusqu'à son arrêt par l'un des deux. Une connexion perdue est remplacée par
 * une nouvelle pendant 60 secondes. [ouvrir] reçoit le numéro de la connexion et les messages qui lui
 * reviennent ; [coupure] est appelée avec true au début d'une coupure et false à son retour ; [horloge] est en
 * millisecondes. S'utilise depuis un seul fil, une seule fois.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SeanceAidee(
    private val liaison: LiaisonPair,
    private val ouvrir: (numero: Int, messages: ReceiveChannel<MessageRecu>) -> ConnexionAidee,
    private val coupure: (Boolean) -> Unit,
    private val horloge: () -> Long,
) {
    private val arret = CompletableDeferred<FinAide>()
    private val retablie = Channel<Unit>(Channel.CONFLATED)
    /** Ce qui arrive va à la connexion en cours, ou à la suivante dès qu'elle est préparée. */
    private var voie = Channel<MessageRecu>(Channel.UNLIMITED)
    /** Le serveur ne permet plus de proposer une nouvelle connexion ; celle en cours continue. */
    private var perdue = false

    fun arreter() {
        arret.complete(FinAide.ARRETEE_ICI)
    }

    suspend fun executer(): FinAide = coroutineScope {
        val reception = launch { distribuer() }
        var fin = FinAide.CONNEXION_PERDUE
        try {
            fin = enchainer()
            fin
        } finally {
            withContext(NonCancellable) {
                if (fin != FinAide.ARRETEE_PAR_L_AIDANT) withTimeoutOrNull(ENVOI_FIN_MS) { essayer(Fin) }
                liaison.terminer()
            }
            reception.cancel()
        }
    }

    private suspend fun enchainer(): FinAide {
        var numero = 1
        var dejaEtablie = false
        var limite: Long? = null
        while (true) {
            val connexion = ouvrir(numero, voie)
            val fin = try {
                val debut = select {
                    arret.onAwait { it }
                    connexion.fin.onAwait { it }
                    connexion.etablie.onAwait { null }
                    limite?.let { onTimeout(reste(it)) { FinAide.CONNEXION_PERDUE } }
                }
                debut ?: run {
                    dejaEtablie = true
                    if (limite != null) coupure(false)
                    limite = null
                    select {
                        arret.onAwait { it }
                        connexion.fin.onAwait { it }
                    }
                }
            } finally {
                connexion.fermer()
            }
            if (arret.isCompleted) return arret.await()
            if (fin == FinAide.ARRETEE_PAR_L_AIDANT || !dejaEtablie && fin == FinAide.CONNEXION_IMPOSSIBLE) return fin
            val fixee = limite ?: (horloge() + DUREE_REPRISE_MS).also {
                limite = it
                if (dejaEtablie) coupure(true)
            }
            if (!preparer(fixee)) return if (arret.isCompleted) arret.await() else FinAide.CONNEXION_PERDUE
            numero++
        }
    }

    private fun reste(limite: Long) = (limite - horloge()).coerceAtLeast(0)

    /** Attend de pouvoir négocier une nouvelle connexion. Renvoie false si la séance est perdue. */
    private suspend fun preparer(limite: Long): Boolean {
        while (reste(limite) > 0 && !arret.isCompleted && !perdue) {
            voie = Channel(Channel.UNLIMITED)
            retablie.tryReceive()
            if (essayer(DemanderRelais)) return true
            // Le retour de la liaison, sa perte ou la fin de la séance.
            select {
                retablie.onReceive {}
                arret.onAwait {}
                onTimeout(reste(limite)) {}
            }
        }
        return false
    }

    private suspend fun distribuer() {
        while (true) {
            val message = liaison.recevoir() ?: break
            if (message == Fin) arret.complete(FinAide.ARRETEE_PAR_L_AIDANT)
            voie.trySend(message)
            if (message == Retablie) retablie.trySend(Unit)
        }
        perdue = true
        voie.close()
        retablie.trySend(Unit)
    }

    private suspend fun essayer(message: MessageRecu): Boolean = try {
        liaison.envoyer(message)
        true
    } catch (_: IOException) {
        false
    }

    private companion object {
        const val DUREE_REPRISE_MS = 60_000L
        const val ENVOI_FIN_MS = 2_000L
    }
}
