package depano.proche

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display
import android.view.Surface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.PeerConnectionFactory
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoFrame
import org.webrtc.VideoTrack

data class Taille(val largeur: Int, val hauteur: Int)

/** Taille de l'image envoyée : paire, et [maximum] points au plus dans sa longueur. */
fun reduire(ecran: Taille, maximum: Int): Taille {
    val echelle = minOf(1f, maximum / maxOf(ecran.largeur, ecran.hauteur).toFloat())
    return Taille((ecran.largeur * echelle).toInt() and 1.inv(), (ecran.hauteur * echelle).toInt() and 1.inv())
}

/** Image de l'écran, partagée par les connexions successives. S'utilise depuis le fil principal. */
class PartageVideo(contexte: Context, private val projection: MediaProjection, private val fin: () -> Unit) {
    private val ecrans = contexte.getSystemService(DisplayManager::class.java)
    private val principal = Handler(Looper.getMainLooper())
    private val egl = EglBase.create()
    val fabrique: PeerConnectionFactory
    private val source: org.webrtc.VideoSource
    val piste: VideoTrack
    private val lecteur: SurfaceTextureHelper
    private val surface: Surface
    private val copie: VirtualDisplay
    private val _taille = MutableStateFlow(mesurer())
    private var fermee = false

    /** Taille réelle de l'écran, qui change quand le téléphone tourne. */
    val taille: StateFlow<Taille> = _taille

    private val suivi = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(ecran: Int) {
            if (ecran == Display.DEFAULT_DISPLAY) adapter()
        }
        override fun onDisplayAdded(ecran: Int) = Unit
        override fun onDisplayRemoved(ecran: Int) = Unit
    }

    // Un écran immobile ne produit rien : la dernière image est répétée, pour un aidant qui vient de se reconnecter.
    private val rappel = object : Runnable {
        override fun run() {
            lecteur.forceFrame()
            principal.postDelayed(this, RAPPEL_MS)
        }
    }

    init {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(contexte.applicationContext).createInitializationOptions(),
        )
        fabrique = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, false, true))
            .createPeerConnectionFactory()
        source = fabrique.createVideoSource(true)
        piste = fabrique.createVideoTrack("ecran", source)
        lecteur = SurfaceTextureHelper.create("Ecran", egl.eglBaseContext)
        val envoyee = reduire(_taille.value, LONGUEUR_MAXIMUM)
        lecteur.setTextureSize(envoyee.largeur, envoyee.hauteur)
        source.capturerObserver.onCapturerStarted(true)
        lecteur.startListening { image ->
            // Une image répétée garde son ancienne date et serait écartée.
            image.buffer.retain()
            val datee = VideoFrame(image.buffer, image.rotation, System.nanoTime())
            source.capturerObserver.onFrameCaptured(datee)
            datee.release()
        }
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = fin()
        }, principal)
        surface = Surface(lecteur.surfaceTexture)
        copie = projection.createVirtualDisplay(
            "Depano", envoyee.largeur, envoyee.hauteur, DisplayMetrics.DENSITY_DEFAULT,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, null,
        ) ?: throw PartageImpossibleException()
        ecrans.registerDisplayListener(suivi, principal)
        principal.postDelayed(rappel, RAPPEL_MS)
    }

    @Suppress("DEPRECATION")
    private fun mesurer(): Taille = DisplayMetrics().also(ecrans.getDisplay(Display.DEFAULT_DISPLAY)::getRealMetrics)
        .let { Taille(it.widthPixels, it.heightPixels) }

    private fun adapter() {
        val nouvelle = mesurer()
        if (fermee || nouvelle == _taille.value) return
        val envoyee = reduire(nouvelle, LONGUEUR_MAXIMUM)
        lecteur.setTextureSize(envoyee.largeur, envoyee.hauteur)
        copie.resize(envoyee.largeur, envoyee.hauteur, DisplayMetrics.DENSITY_DEFAULT)
        _taille.value = nouvelle
    }

    /** À appeler quand plus aucune connexion n'utilise [piste]. */
    fun fermer() {
        if (fermee) return
        fermee = true
        principal.removeCallbacks(rappel)
        ecrans.unregisterDisplayListener(suivi)
        copie.release()
        projection.stop()
        lecteur.stopListening()
        source.capturerObserver.onCapturerStopped()
        surface.release()
        piste.dispose()
        source.dispose()
        lecteur.dispose()
        fabrique.dispose()
        egl.release()
    }

    private companion object {
        const val LONGUEUR_MAXIMUM = 1920
        const val RAPPEL_MS = 1_000L
    }
}
