package depano.proche

import android.annotation.SuppressLint
import android.content.res.Resources
import android.os.SystemClock
import depano.aide.Action
import depano.aide.ConnexionAidee
import depano.aide.FinAide
import depano.aide.Fraicheur
import depano.aide.lireAction
import depano.verification.Candidat
import depano.verification.Fin
import depano.verification.LiaisonPair
import depano.verification.MessageRecu
import depano.verification.Offre
import depano.verification.Relais
import depano.verification.Reponse
import depano.verification.Reprendre
import depano.verification.Retablie
import depano.verification.Secours
import depano.verification.TunnelSecours
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.RtpParameters
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription

/** Une connexion avec l'aidant, directe ou à défaut par le serveur : envoie l'écran et exécute les actions reçues. */
class ConnexionWebRtc(
    private val video: PartageVideo,
    private val numero: Int,
    private val messages: ReceiveChannel<MessageRecu>,
    private val liaison: LiaisonPair,
    parente: CoroutineScope,
) : ConnexionAidee {
    override val etablie = CompletableDeferred<Unit>()
    override val fin = CompletableDeferred<FinAide>()

    private val portee = parente + Job(parente.coroutineContext[Job])
    private val relais = CompletableDeferred<Relais>()
    private val envois = Channel<MessageRecu>(Channel.UNLIMITED)
    private val fraicheur = Fraicheur()
    private var pair: PeerConnection? = null
    private var actions: DataChannel? = null
    private var reponseRecue = false
    private val repondue = CompletableDeferred<Unit>()
    private var tunnel: TunnelSecours? = null

    init {
        portee.launch { recevoir() }
        portee.launch { for (message in envois) envoyer(message) }
        portee.launch {
            try {
                val annonce = withTimeoutOrNull(ATTENTE_RELAIS_MS) { relais.await() }
                proposer(annonce)
                annonce?.secours?.let { launch { secourir(it) } }
            } catch (_: NegociationException) {
                fin.complete(FinAide.CONNEXION_IMPOSSIBLE)
            }
            withTimeoutOrNull(ATTENTE_CONNEXION_MS) { etablie.await() } ?: fin.complete(FinAide.CONNEXION_IMPOSSIBLE)
        }
    }

    override fun fermer() {
        portee.cancel()
        ServiceToucher.actif.value?.oublier()
        actions?.unregisterObserver()
        actions?.dispose()
        actions = null
        pair?.dispose()
        pair = null
        tunnel?.close()
        tunnel = null
    }

    /** Sans liaison directe, passe par le serveur jusqu'à la fin de la connexion. L'aidant fait de même. */
    private suspend fun secourir(secours: Secours) {
        if (withTimeoutOrNull(if (numero > 1) ATTENTE_DIRECTE_REPRISE_MS else ATTENTE_DIRECTE_MS) { etablie.await() } != null) return
        val tunnel = TunnelSecours(secours).also { tunnel = it }
        tunnel.pret.await()
        repondue.await()
        if (!etablie.isCompleted) pair?.addIceCandidate(IceCandidate("", 0, tunnel.candidat))
    }

    private suspend fun proposer(relais: Relais?) {
        val ice = relais?.serveurs.orEmpty().map {
            PeerConnection.IceServer.builder(it.urls)
                .setUsername(it.utilisateur ?: "").setPassword(it.motDePasse ?: "").createIceServer()
        }
        val pair = video.fabrique.createPeerConnection(PeerConnection.RTCConfiguration(ice), Observateur()) ?: throw NegociationException(null)
        this.pair = pair
        val envoi = pair.addTransceiver(
            video.piste, RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY),
        )
        // Le téléphone a un circuit dédié au H.264 : il chauffe moins.
        envoi.setCodecPreferences(
            video.fabrique.getRtpSenderCapabilities(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO).codecs.sortedByDescending { it.name == "H264" },
        )
        actions = pair.createDataChannel("actions", DataChannel.Init()).also { it.registerObserver(Canal(it)) }
        val offre = attendre { pair.createOffer(it, MediaConstraints()) }!!
        // L'offre part avant les adresses, que la ligne suivante fait chercher.
        envois.trySend(Offre(offre.description, numero))
        attendre { pair.setLocalDescription(it, offre) }
        envoi.sender.parameters = envoi.sender.parameters.apply {
            // Un texte net compte plus qu'un mouvement fluide.
            degradationPreference = RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION
            encodings.forEach {
                it.maxBitrateBps = DEBIT_MAXIMUM
                it.maxFramerate = IMAGES_PAR_SECONDE
            }
        }
    }

    private suspend fun recevoir() {
        for (message in messages) when (message) {
            is Relais -> relais.complete(message)
            Fin -> fin.complete(FinAide.ARRETEE_PAR_L_AIDANT)
            // Une offre envoyée juste avant une coupure du serveur a pu se perdre.
            Retablie -> if (!etablie.isCompleted) fin.complete(FinAide.CONNEXION_PERDUE)
            is Reprendre -> if (message.numero == numero) fin.complete(FinAide.CONNEXION_PERDUE)
            is Reponse -> pair?.takeIf { message.numero == numero && !reponseRecue }?.let { p ->
                reponseRecue = true
                try {
                    attendre { p.setRemoteDescription(it, SessionDescription(SessionDescription.Type.ANSWER, message.sdp)) }
                    repondue.complete(Unit)
                } catch (_: NegociationException) {
                    fin.complete(FinAide.CONNEXION_IMPOSSIBLE)
                }
            }
            is Candidat -> if (message.numero == numero && reponseRecue)
                pair?.addIceCandidate(IceCandidate(message.mid ?: "", message.index, message.texte))
            else -> Unit
        }
        // Le serveur n'est plus utile une fois les deux appareils reliés.
        if (!etablie.isCompleted) fin.complete(FinAide.CONNEXION_PERDUE)
    }

    private suspend fun envoyer(message: MessageRecu) {
        try {
            liaison.envoyer(message)
        } catch (_: IOException) {
            // La réception constate la perte.
        }
    }

    private fun suivre(etat: PeerConnection.PeerConnectionState) {
        when (etat) {
            PeerConnection.PeerConnectionState.CONNECTED -> etablie.complete(Unit)
            PeerConnection.PeerConnectionState.DISCONNECTED -> portee.launch {
                ServiceToucher.actif.value?.oublier()
                delay(ATTENTE_RETOUR_MS)
                if (pair?.connectionState() != PeerConnection.PeerConnectionState.CONNECTED) fin.complete(FinAide.CONNEXION_PERDUE)
            }
            PeerConnection.PeerConnectionState.FAILED, PeerConnection.PeerConnectionState.CLOSED ->
                fin.complete(if (etablie.isCompleted) FinAide.CONNEXION_PERDUE else FinAide.CONNEXION_IMPOSSIBLE)
            else -> Unit
        }
    }

    /** Dit à l'aidant la taille de l'écran et s'il peut le toucher, à l'ouverture puis à chaque changement. */
    private suspend fun annoncer(canal: DataChannel) =
        combine(video.taille, ServiceToucher.actif) { taille, service -> taille to (service != null) }.collect { (taille, tactile) ->
            for (m in listOf(
                JSONObject().put("t", "ecran").put("l", taille.largeur).put("h", taille.hauteur).put("n", 1).put("total", 1),
                JSONObject().put("t", "toucher").put("b", tactile).put("g", commandeParGestes()),
            )) canal.send(DataChannel.Buffer(ByteBuffer.wrap(m.toString().toByteArray()), false))
        }

    /** Vrai si le téléphone n'affiche pas les boutons Récents, Accueil et Retour. */
    @SuppressLint("DiscouragedApi")
    private fun commandeParGestes(): Boolean {
        val systeme = Resources.getSystem()
        val nom = systeme.getIdentifier("config_navBarInteractionMode", "integer", "android")
        return nom != 0 && systeme.getInteger(nom) == 2
    }

    private fun agir(action: Action) {
        if (fraicheur.accepter(action, SystemClock.elapsedRealtime())) ServiceToucher.actif.value?.agir(action, video.taille.value)
    }

    /** Les appels arrivent sur les fils de WebRTC. */
    private inner class Canal(private val canal: DataChannel) : DataChannel.Observer {
        override fun onStateChange() {
            if (canal.state() == DataChannel.State.OPEN) portee.launch(Dispatchers.Main) { annoncer(canal) }
        }
        override fun onMessage(tampon: DataChannel.Buffer) {
            val octets = ByteArray(tampon.data.remaining()).also(tampon.data::get)
            val action = lireAction(octets.decodeToString()) ?: return
            portee.launch(Dispatchers.Main) { agir(action) }
        }
        override fun onBufferedAmountChange(precedent: Long) = Unit
    }

    private inner class Observateur : PeerConnection.Observer {
        override fun onIceCandidate(c: IceCandidate) {
            envois.trySend(Candidat(c.sdp, c.sdpMid, c.sdpMLineIndex, numero))
        }
        override fun onConnectionChange(etat: PeerConnection.PeerConnectionState) {
            portee.launch(Dispatchers.Main) { suivre(etat) }
        }
        override fun onDataChannel(canal: DataChannel) = Unit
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
        const val ATTENTE_RELAIS_MS = 6_000L
        // La liaison directe est toujours essayée d'abord : elle est plus rapide et ne coûte rien au serveur.
        const val ATTENTE_DIRECTE_MS = 4_000L
        // L'image est figée : la liaison directe, qui répond en une seconde, a moins de temps.
        const val ATTENTE_DIRECTE_REPRISE_MS = 2_000L
        const val ATTENTE_CONNEXION_MS = 18_000L
        const val ATTENTE_RETOUR_MS = 7_000L
        const val DEBIT_MAXIMUM = 4_000_000
        const val IMAGES_PAR_SECONDE = 30
    }
}

private class NegociationException(message: String?) : Exception(message)

/** Attend la réponse d'un appel WebRTC. Seule la création d'une offre renvoie une description. */
private suspend fun attendre(appel: (SdpObserver) -> Unit): SessionDescription? = suspendCancellableCoroutine { suite ->
    appel(object : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription) = suite.resume(description)
        override fun onSetSuccess() = suite.resume(null)
        override fun onCreateFailure(erreur: String?) = suite.resumeWithException(NegociationException(erreur))
        override fun onSetFailure(erreur: String?) = suite.resumeWithException(NegociationException(erreur))
    })
}
