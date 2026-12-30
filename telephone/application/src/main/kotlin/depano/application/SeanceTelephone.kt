package depano.application

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import depano.verification.AppareilTelephone
import depano.verification.Candidat
import depano.verification.DemanderRelais
import depano.verification.Fin
import depano.verification.LiaisonReprenable
import depano.verification.MessageRecu
import depano.verification.Offre
import depano.verification.Relais
import depano.verification.Reponse
import depano.verification.Reprendre
import depano.verification.Reprise
import depano.verification.Retablie
import depano.verification.Secours
import depano.verification.ServeurIce
import depano.verification.TunnelSecours
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject
import org.webrtc.CandidatePairChangeEvent
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoSink
import org.webrtc.VideoTrack

enum class FinSeance { ARRETEE_ICI, ARRETEE_PAR_LE_PC, REFUSEE, CONNEXION_PERDUE, CONNEXION_IMPOSSIBLE }

sealed interface EtatSeance {
    /** Le PC n'a pas encore donné son accord. */
    data object Accord : EtatSeance
    data object Connexion : EtatSeance
    data object EnCours : EtatSeance
    /** Réseau coupé depuis peu : l'image est figée. */
    data object Reconnexion : EtatSeance
    data class Finie(val fin: FinSeance) : EtatSeance
}

internal val EtatSeance.etablie get() = this == EtatSeance.EnCours || this == EtatSeance.Reconnexion

/**
 * Pendant une coupure, WebRTC garderait les actions pour les livrer d'un coup au retour, sur un
 * écran qui a pu changer. Seuls les relâchements passent, pour ne rien laisser enfoncé.
 */
internal fun estTransmise(etat: EtatSeance, action: String): Boolean = when (etat) {
    EtatSeance.EnCours -> true
    EtatSeance.Reconnexion -> JSONObject(action).let {
        it.getString("t") in setOf("touche", "bouton") && !it.getBoolean("bas")
    }
    else -> false
}

/** Ajoute le moment de l'action : le PC ignore celles qu'une coupure a retardées. */
internal fun dater(action: String, instant: Long): String = JSONObject(action).put("i", instant).toString()

/** Droits de Dépano sur le PC. Après [REFUSE] ou [ECHEC], la séance continue sans. */
enum class Droits { NORMAL, DEMANDE, REFUSE, ECHEC, ADMIN }

internal fun lireDroits(message: JSONObject): Droits? =
    message.getString("e").let { recu -> Droits.entries.firstOrNull { it.name.lowercase() == recu } }

/** Mode relais : sans liaison directe, à cause d'un VPN par exemple, la séance passe par le serveur. */
enum class ModeRelais { INACTIF, PASSAGE, ACTIF }

/** Seul le passage par le serveur donne à WebRTC une adresse de ce téléphone comme destinataire. */
internal fun estRelais(destinataire: String): Boolean = " 127.0.0.1 " in destinataire

/** Repère une liaison muette au compteur de ce qui en arrive, relevé régulièrement. */
internal class Ecoute(private val maximum: Long) {
    private var recus = -1L
    private var depuis = 0L

    fun muette(compteur: Long, maintenant: Long): Boolean {
        if (compteur != recus) {
            recus = compteur
            depuis = maintenant
        }
        return maintenant - depuis >= maximum
    }
}

/** [numero] commence à 1, sur [total] écrans. */
data class EcranPc(val largeur: Int, val hauteur: Int, val numero: Int = 1, val total: Int = 1)

/**
 * Séance avec un PC vérifié : reçoit son écran et envoie les actions. Le PC propose une nouvelle
 * connexion après une coupure. S'utilise depuis le fil principal.
 */
class SeanceTelephone(contexte: Context, private val liaison: LiaisonReprenable) {
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _etat = MutableStateFlow<EtatSeance>(EtatSeance.Accord)
    private val _ecran = MutableStateFlow<EcranPc?>(null)
    private val _droits = MutableStateFlow(Droits.NORMAL)
    private val _attente = MutableStateFlow(false)
    private val _telephone = MutableStateFlow<Boolean?>(null)
    private val _relais = MutableStateFlow(ModeRelais.INACTIF)
    private val _silence = MutableStateFlow(false)
    private val _tactile = MutableStateFlow(true)
    private val _sansBoutons = MutableStateFlow(false)
    private val reprise = Reprise(SystemClock::elapsedRealtime)
    private val affichages = mutableSetOf<VideoSink>()
    private var video: VideoTrack? = null
    private val envois = Channel<MessageRecu>(Channel.UNLIMITED)

    val egl: EglBase = EglBase.create()
    private val fabrique: PeerConnectionFactory
    private var pair: PeerConnection? = null
    private var actions: DataChannel? = null
    private var serveurs = emptyList<ServeurIce>()
    private var secours: Secours? = null
    private var tunnel: TunnelSecours? = null
    private var passage: Job? = null
    private var ecoute: Job? = null
    private var delai: Job? = null
    private var relance: Job? = null
    private var retablieLe = Long.MIN_VALUE / 2
    /** Le serveur ne permet plus de reprendre ; la connexion en cours continue. */
    private var sansRetour = false

    val etat: StateFlow<EtatSeance> = _etat
    val ecran: StateFlow<EcranPc?> = _ecran
    /** Vrai si l'appareil aidé est un téléphone. Null tant qu'il n'a pas pu le dire. */
    val telephone: StateFlow<Boolean?> = _telephone
    /** Faux si le proche n'a pas permis de toucher l'écran de son téléphone. */
    val tactile: StateFlow<Boolean> = _tactile
    /** Vrai si le téléphone aidé se commande par gestes : ses boutons Récents, Accueil et Retour ne sont pas à l'écran. */
    val sansBoutons: StateFlow<Boolean> = _sansBoutons
    val droits: StateFlow<Droits> = _droits
    val relais: StateFlow<ModeRelais> = _relais
    /** Vrai quand plus rien n'arrive de l'appareil aidé, avant même que la coupure soit certaine. */
    val silence: StateFlow<Boolean> = _silence
    /** Windows cache l'écran tant que le parent ne lui a pas répondu. */
    val attente: StateFlow<Boolean> = _attente

    private val reseaux = contexte.getSystemService(ConnectivityManager::class.java)
    private val suiviReseau = object : ConnectivityManager.NetworkCallback() {
        private var actuel: Network? = null

        override fun onAvailable(reseau: Network) {
            // La liaison avec le serveur passait par l'ancien réseau.
            if (actuel != null && actuel != reseau) portee.launch(Dispatchers.Main) { liaison.relancer() }
            actuel = reseau
        }
    }

    init {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(contexte.applicationContext).createInitializationOptions(),
        )
        fabrique = PeerConnectionFactory.builder()
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .createPeerConnectionFactory()
        portee.launch { recevoir() }
        portee.launch {
            // Un téléphone se présente aussitôt vérifié, un PC ne dit rien.
            delay(PRESENTATION_MS)
            _telephone.compareAndSet(null, false)
        }
        portee.launch { for (message in envois) envoyer(message) }
        limiter(ATTENTE_ACCORD_MS, FinSeance.CONNEXION_PERDUE)
        reseaux.registerDefaultNetworkCallback(suiviReseau)
    }

    /** L'image suit les connexions successives. */
    fun afficher(affichage: VideoSink) {
        affichages += affichage
        video?.addSink(affichage)
    }

    fun masquer(affichage: VideoSink) {
        if (affichages.remove(affichage)) video?.removeSink(affichage)
    }

    /** Envoie une action, sans effet hors d'une séance en cours. */
    fun agir(action: String) {
        if (!estTransmise(_etat.value, action)) return
        actions?.takeIf { it.state() == DataChannel.State.OPEN }
            ?.send(DataChannel.Buffer(ByteBuffer.wrap(dater(action, SystemClock.elapsedRealtime()).toByteArray()), false))
    }

    fun arreter() = terminer(FinSeance.ARRETEE_ICI)

    private suspend fun recevoir() {
        while (true) {
            val message = liaison.recevoir() ?: break
            when (message) {
                is Relais -> {
                    serveurs = message.serveurs
                    secours = message.secours
                }
                is Offre -> {
                    _telephone.compareAndSet(null, false)
                    if (reprise.accepter(message.numero)) repondre(message)
                }
                is Candidat -> if (reprise.estActuelle(message.numero))
                    pair?.addIceCandidate(IceCandidate(message.mid ?: "", message.index, message.texte))
                Retablie -> {
                    retablieLe = SystemClock.elapsedRealtime()
                    if (reprise.enCoupure) envoyer(Reprendre(reprise.numero))
                }
                Fin -> terminer(if (reprise.numero == 0) FinSeance.REFUSEE else FinSeance.ARRETEE_PAR_LE_PC)
                AppareilTelephone -> _telephone.value = true
                is Reponse, is Reprendre, DemanderRelais -> Unit
            }
        }
        sansRetour = true
        if (_etat.value != EtatSeance.EnCours) terminer(FinSeance.CONNEXION_PERDUE)
    }

    private suspend fun repondre(offre: Offre) {
        if (reprise.dejaEtablie) {
            couper()
        } else {
            _etat.value = EtatSeance.Connexion
            limiter(ATTENTE_CONNEXION_MS, FinSeance.CONNEXION_IMPOSSIBLE)
        }
        relance?.cancel()
        liberer()
        _attente.value = false
        val ice = serveurs.map {
            PeerConnection.IceServer.builder(it.urls)
                .setUsername(it.utilisateur ?: "").setPassword(it.motDePasse ?: "").createIceServer()
        }
        val pair = fabrique.createPeerConnection(PeerConnection.RTCConfiguration(ice), Observateur(offre.numero))
            ?: return terminer(FinSeance.CONNEXION_IMPOSSIBLE)
        this.pair = pair
        try {
            attendre { pair.setRemoteDescription(it, SessionDescription(SessionDescription.Type.OFFER, offre.sdp)) }
            val reponse = attendre { pair.createAnswer(it, MediaConstraints()) }!!
            // La réponse part avant les adresses, que la ligne suivante fait chercher.
            envois.trySend(Reponse(reponse.description, offre.numero))
            attendre { pair.setLocalDescription(it, reponse) }
            secours?.let { passage = portee.launch { secourir(it, offre.numero) } }
        } catch (_: NegociationException) {
            terminer(FinSeance.CONNEXION_IMPOSSIBLE)
        }
    }

    /** Sans liaison directe, passe par le serveur jusqu'à la fin de la connexion. L'autre appareil fait de même. */
    private suspend fun secourir(secours: Secours, numero: Int) {
        delay(if (numero > 1) ATTENTE_DIRECTE_REPRISE_MS else ATTENTE_DIRECTE_MS)
        if (!reprise.estActuelle(numero) || _etat.value == EtatSeance.EnCours) return
        _relais.value = ModeRelais.PASSAGE
        val tunnel = TunnelSecours(secours).also { tunnel = it }
        tunnel.pret.await()
        if (_etat.value != EtatSeance.EnCours) pair?.addIceCandidate(IceCandidate("", 0, tunnel.candidat))
    }

    /** Libère la connexion précédente. La dernière image reste affichée. */
    private fun liberer() {
        affichages.forEach { video?.removeSink(it) }
        video = null
        actions?.unregisterObserver()
        actions = null
        ecoute?.cancel()
        pair?.dispose()
        pair = null
        passage?.cancel()
        tunnel?.close()
        tunnel = null
        _relais.value = ModeRelais.INACTIF
        _silence.value = false
    }

    /** WebRTC ne signale une coupure qu'après plusieurs secondes d'image figée. */
    private suspend fun ecouter(pair: PeerConnection) {
        val ecoute = Ecoute(SILENCE_MS)
        while (true) {
            val rapport = suspendCancellableCoroutine { suite -> pair.getStats { suite.resume(it) } }
            // Les réponses de l'autre appareil comptent aussi : un écran immobile n'envoie aucune image.
            val recus = rapport.statsMap.values.filter { it.type == "candidate-pair" }.sumOf { voie ->
                RECUS.sumOf { (voie.members[it] as? Number)?.toLong() ?: 0L }
            }
            _silence.value = ecoute.muette(recus, SystemClock.elapsedRealtime())
            delay(ECOUTE_MS)
        }
    }

    private fun couper() {
        reprise.coupee()
        _etat.value = EtatSeance.Reconnexion
        // Sans serveur, seul un retour spontané du réseau peut encore sauver la connexion.
        limiter(if (sansRetour) ATTENTE_RETOUR_MS else reprise.reste, FinSeance.CONNEXION_PERDUE)
    }

    private fun lire(texte: String) {
        try {
            val message = JSONObject(texte)
            when (message.getString("t")) {
                "ecran" -> lireEcran(message)?.let { _ecran.value = it }
                "droits" -> lireDroits(message)?.let { _droits.value = it }
                "toucher" -> {
                    _tactile.value = message.getBoolean("b")
                    _sansBoutons.value = message.optBoolean("g")
                }
                "attente" -> _attente.value = message.getBoolean("b")
            }
        } catch (_: JSONException) {
        }
    }

    /** Demande une nouvelle connexion au PC, par une liaison dont on est sûr qu'elle fonctionne. */
    private fun relancer(attente: Long) {
        relance?.cancel()
        relance = portee.launch {
            delay(attente)
            if (SystemClock.elapsedRealtime() - retablieLe < LIAISON_FRAICHE_MS) envoyer(Reprendre(reprise.numero))
            else liaison.relancer()
        }
    }

    private suspend fun envoyer(message: MessageRecu) {
        try {
            liaison.envoyer(message)
        } catch (_: IOException) {
            // Une séance établie continue sans le serveur ; sinon la réception signale la perte.
        }
    }

    private fun limiter(duree: Long, fin: FinSeance) {
        delai?.cancel()
        delai = portee.launch {
            delay(duree)
            terminer(fin)
        }
    }

    private fun suivre(connexion: PeerConnection.PeerConnectionState) {
        if (_etat.value is EtatSeance.Finie) return
        when (connexion) {
            PeerConnection.PeerConnectionState.CONNECTED -> {
                delai?.cancel()
                relance?.cancel()
                reprise.connectee()
                // La liaison directe a finalement abouti avant le passage par le serveur.
                if (_relais.value == ModeRelais.PASSAGE) _relais.value = ModeRelais.INACTIF
                _etat.value = EtatSeance.EnCours
                ecoute?.cancel()
                ecoute = pair?.let { portee.launch { ecouter(it) } }
            }
            PeerConnection.PeerConnectionState.DISCONNECTED -> if (reprise.dejaEtablie) {
                couper()
                relancer(RETOUR_SPONTANE_MS)
            }
            PeerConnection.PeerConnectionState.FAILED, PeerConnection.PeerConnectionState.CLOSED ->
                if (reprise.dejaEtablie) {
                    couper()
                    relancer(0)
                } else {
                    terminer(FinSeance.CONNEXION_IMPOSSIBLE)
                }
            else -> Unit
        }
    }

    private fun terminer(fin: FinSeance) {
        if (_etat.value is EtatSeance.Finie) return
        _etat.value = EtatSeance.Finie(fin)
        reseaux.unregisterNetworkCallback(suiviReseau)
        portee.launch {
            if (fin != FinSeance.ARRETEE_PAR_LE_PC && fin != FinSeance.REFUSEE)
                withTimeoutOrNull(ENVOI_FIN_MS) { envoyer(Fin) }
            liaison.terminer()
            liberer()
            fabrique.dispose()
            egl.release()
            portee.cancel()
        }
    }

    /** Les appels arrivent sur les fils de WebRTC. */
    private inner class Observateur(private val numero: Int) : PeerConnection.Observer {
        /** Une connexion remplacée peut encore prévenir de sa fin. */
        private fun siActuelle(action: () -> Unit) {
            portee.launch(Dispatchers.Main) {
                if (reprise.estActuelle(numero) && _etat.value !is EtatSeance.Finie) action()
            }
        }

        override fun onIceCandidate(c: IceCandidate) {
            envois.trySend(Candidat(c.sdp, c.sdpMid, c.sdpMLineIndex, numero))
        }

        override fun onConnectionChange(etat: PeerConnection.PeerConnectionState) {
            siActuelle { suivre(etat) }
        }

        override fun onSelectedCandidatePairChanged(choix: CandidatePairChangeEvent) {
            val relais = estRelais(choix.remote.sdp)
            siActuelle { _relais.value = if (relais) ModeRelais.ACTIF else ModeRelais.INACTIF }
        }

        override fun onAddTrack(recepteur: RtpReceiver, flux: Array<out MediaStream>) {
            val piste = recepteur.track() as? VideoTrack ?: return
            siActuelle {
                video = piste
                affichages.forEach(piste::addSink)
            }
        }

        override fun onDataChannel(canal: DataChannel) {
            if (canal.label() != "actions") return
            canal.registerObserver(object : DataChannel.Observer {
                override fun onMessage(tampon: DataChannel.Buffer) {
                    val octets = ByteArray(tampon.data.remaining()).also(tampon.data::get)
                    portee.launch(Dispatchers.Main) { if (reprise.estActuelle(numero)) lire(octets.decodeToString()) }
                }
                override fun onStateChange() = Unit
                override fun onBufferedAmountChange(precedent: Long) = Unit
            })
            siActuelle { actions = canal }
        }

        override fun onSignalingChange(etat: PeerConnection.SignalingState) = Unit
        override fun onIceConnectionChange(etat: PeerConnection.IceConnectionState) = Unit
        override fun onIceConnectionReceivingChange(recoit: Boolean) = Unit
        override fun onIceGatheringChange(etat: PeerConnection.IceGatheringState) = Unit
        override fun onIceCandidatesRemoved(candidats: Array<out IceCandidate>) = Unit
        override fun onAddStream(flux: MediaStream) = Unit
        override fun onRemoveStream(flux: MediaStream) = Unit
        override fun onRenegotiationNeeded() = Unit
    }

    private companion object {
        // Le parent dispose d'une minute pour accepter.
        const val PRESENTATION_MS = 1_500L
        const val ATTENTE_ACCORD_MS = 90_000L
        const val ATTENTE_CONNEXION_MS = 25_000L
        const val ATTENTE_RETOUR_MS = 10_000L
        const val ENVOI_FIN_MS = 2_000L
        // La liaison directe est toujours essayée d'abord : elle est plus rapide et ne coûte rien au serveur.
        const val ATTENTE_DIRECTE_MS = 4_000L
        // Même sur un écran immobile, un appareil relié répond au moins toutes les 2,5 secondes.
        const val SILENCE_MS = 3_500L
        const val ECOUTE_MS = 500L
        val RECUS = listOf("bytesReceived", "requestsReceived", "responsesReceived")
        // L'image est figée : la liaison directe, qui répond en une seconde, a moins de temps.
        const val ATTENTE_DIRECTE_REPRISE_MS = 2_000L
        // Une courte coupure se répare souvent seule.
        const val RETOUR_SPONTANE_MS = 3_000L
        const val LIAISON_FRAICHE_MS = 10_000L

        fun lireEcran(m: JSONObject): EcranPc? =
            EcranPc(m.getInt("l"), m.getInt("h"), m.getInt("n"), m.getInt("total"))
                .takeIf { it.largeur > 0 && it.hauteur > 0 && it.numero in 1..it.total }
    }
}

private class NegociationException(message: String?) : Exception(message)

/** Attend la réponse d'un appel WebRTC. Seule la création d'une réponse renvoie une description. */
private suspend fun attendre(appel: (SdpObserver) -> Unit): SessionDescription? = suspendCancellableCoroutine { suite ->
    appel(object : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription) = suite.resume(description)
        override fun onSetSuccess() = suite.resume(null)
        override fun onCreateFailure(erreur: String?) = suite.resumeWithException(NegociationException(erreur))
        override fun onSetFailure(erreur: String?) = suite.resumeWithException(NegociationException(erreur))
    })
}
