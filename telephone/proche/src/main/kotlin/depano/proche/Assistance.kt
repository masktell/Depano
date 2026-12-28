package depano.proche

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import depano.aide.FinAide
import depano.aide.SeanceAidee
import depano.verification.APPLICATION_PROCHE
import depano.verification.AppareilTelephone
import depano.verification.AttenteAidant
import depano.verification.Fin
import depano.verification.FinDuCodeException
import depano.verification.LiaisonPair
import depano.verification.MessageRecu
import depano.verification.MiseAJour
import depano.verification.chercherMiseAJour
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Une aide, du code affiché jusqu'à son arrêt. S'utilise depuis le fil principal. */
class Assistance(private val contexte: Context) {
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _etat = MutableStateFlow<Etat>(Etat.Accueil)
    private val _miseAJour = MutableStateFlow<MiseAJour?>(null)
    private var travail: Job? = null
    private var seance: SeanceAidee? = null
    /** Autorisation de partage donnée par Android, ou null si le proche refuse. */
    private var accord: CompletableDeferred<Intent?>? = null

    val reglages = Reglages(contexte)
    val etat: StateFlow<Etat> = _etat
    /** Version plus récente à proposer. */
    val miseAJour: StateFlow<MiseAJour?> = _miseAJour

    init {
        portee.launch {
            val version = contexte.packageManager.getPackageInfo(contexte.packageName, 0).versionName
            _miseAJour.value = version?.let { chercherMiseAJour(it, APPLICATION_PROCHE) }
        }
        // Le bandeau reste au-dessus des autres applications pendant toute l'aide.
        portee.launch { etat.collect { ServiceToucher.actif.value?.montrerBandeau(it, ::arreter) } }
        portee.launch { ServiceToucher.actif.collect { it?.montrerBandeau(etat.value, ::arreter) } }
        // L'accès à l'écran ne reste pas ouvert si aucune aide ne suit.
        portee.launch {
            combine(etat.map { it.auRepos }.distinctUntilChanged(), ServiceToucher.actif) { repos, service -> service.takeIf { repos } }
                .collectLatest {
                    if (it != null) {
                        delay(ACCES_SANS_AIDE_MS)
                        it.disableSelf()
                    }
                }
        }
    }

    fun demanderCode() {
        if (travail?.isActive == true) return
        val serveur = reglages.serveur ?: return
        val motDePasse = reglages.motDePasse ?: return
        travail = portee.launch {
            _etat.value = Etat.Preparation
            val motif =
                try {
                    val attente = AttenteAidant.ouvrir(serveur, motDePasse)
                    conduire(attente.attendre { _etat.value = Etat.Code(it, SystemClock.elapsedRealtime() + DUREE_CODE_MS) })
                } catch (e: FinDuCodeException) {
                    motif(e.motif)
                } catch (_: PartageImpossibleException) {
                    MotifArret.ERREUR
                }
            _etat.value = Etat.Fin(motif)
            if (motif.termineLAide) ServiceToucher.actif.value?.disableSelf()
        }
    }

    /** [partage] est la réponse d'Android à la demande de partage de l'écran. */
    fun accepter(partage: Intent) {
        accord?.complete(partage)
    }

    fun refuser() {
        accord?.complete(null)
    }

    /** Arrête ce qui est en cours : l'aide, ou l'attente d'un aidant. */
    fun arreter() {
        seance?.let { return it.arreter() }
        if (accord != null) return refuser()
        if (travail?.isActive != true) return
        travail?.cancel()
        _etat.value = Etat.Accueil
    }

    private suspend fun conduire(liaison: LiaisonPair): MotifArret = coroutineScope {
        val surveillee = LiaisonSurveillee(liaison)
        val reception = launch { surveillee.lire() }
        try {
            try {
                surveillee.envoyer(AppareilTelephone)
            } catch (_: IOException) {
                // L'aidant voit seulement un écran sans savoir que c'est celui d'un téléphone.
            }
            val reponse = CompletableDeferred<Intent?>().also { accord = it }
            _etat.value = Etat.Demande
            var partie = false
            val partage = withTimeoutOrNull(DUREE_DEMANDE_MS) {
                select {
                    surveillee.partie.onAwait { partie = true; null }
                    reponse.onAwait { it }
                }
            }
            accord = null
            if (partage == null) {
                terminer(surveillee)
                return@coroutineScope sansPartage(aidantParti = partie, repondu = reponse.isCompleted)
            }
            motif(partager(surveillee, partage))
        } finally {
            accord = null
            reception.cancel()
            withContext(NonCancellable) { liaison.terminer() }
        }
    }

    private suspend fun partager(liaison: LiaisonPair, partage: Intent): FinAide {
        val reponse = CompletableDeferred<PartageVideo>()
        ServicePartage.attendu = ServicePartage.Demande(partage, reponse) { portee.launch { seance?.arreter() } }
        ContextCompat.startForegroundService(contexte, Intent(contexte, ServicePartage::class.java))
        val veille = garderAllume()
        try {
            val video = withTimeoutOrNull(OUVERTURE_PARTAGE_MS) { reponse.await() } ?: throw PartageImpossibleException()
            val nouvelle = SeanceAidee(
                liaison,
                { numero, messages -> ConnexionWebRtc(video, numero, messages, liaison, portee) },
                { coupee -> _etat.value = if (coupee) Etat.Reconnexion else Etat.EnCours },
                SystemClock::elapsedRealtime,
            )
            seance = nouvelle
            _etat.value = Etat.EnCours
            return nouvelle.executer()
        } finally {
            seance = null
            ServicePartage.attendu = null
            contexte.stopService(Intent(contexte, ServicePartage::class.java))
            veille.release()
        }
    }

    /** Un écran qui s'éteint couperait l'aide. */
    @Suppress("DEPRECATION")
    @SuppressLint("WakelockTimeout")
    private fun garderAllume(): PowerManager.WakeLock = contexte.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "depano:aide").apply { acquire() }

    private suspend fun terminer(liaison: LiaisonPair) {
        try {
            withTimeoutOrNull(ENVOI_FIN_MS) { liaison.envoyer(Fin) }
        } catch (_: IOException) {
        }
    }

    /** Remarque le départ de l'aidant pendant que le proche réfléchit, sans perdre les autres messages. */
    private class LiaisonSurveillee(private val liaison: LiaisonPair) : LiaisonPair by liaison {
        private val recus = Channel<MessageRecu>(Channel.UNLIMITED)
        val partie = CompletableDeferred<Unit>()

        suspend fun lire() {
            while (true) {
                val message = liaison.recevoir() ?: break
                recus.trySend(message)
                if (message == Fin) partie.complete(Unit)
            }
            recus.close()
            partie.complete(Unit)
        }

        override suspend fun recevoir(): MessageRecu? = recus.receiveCatching().getOrNull()
    }

    private companion object {
        const val ACCES_SANS_AIDE_MS = 15 * 60_000L
        const val DUREE_CODE_MS = 5 * 60_000L
        /** Le temps de lire l'alerte, puis de répondre à la question d'Android. */
        const val DUREE_DEMANDE_MS = 3 * 60_000L
        const val OUVERTURE_PARTAGE_MS = 10_000L
        const val ENVOI_FIN_MS = 2_000L
    }
}

class PartageImpossibleException : Exception()
