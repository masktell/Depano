package depano.application

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.view.TextureView
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink

/**
 * Affiche l'écran du PC. L'image est dessinée une fois à sa taille d'origine, puis placée par une
 * transformation : zoomer ne demande aucune nouvelle image.
 */
class VuePc(contexte: Context, egl: EglBase.Context, private val imageAffichee: () -> Unit) : TextureView(contexte), TextureView.SurfaceTextureListener, VideoSink {
    private val rendu = EglRenderer("Depano").apply { init(egl, EglBase.CONFIG_PLAIN, GlRectDrawer()) }
    private var taille = 0 to 0

    init {
        // La salle se voit autour de l'image.
        isOpaque = false
        surfaceTextureListener = this
    }

    override fun onFrame(image: VideoFrame) {
        val nouvelle = image.rotatedWidth to image.rotatedHeight
        if (nouvelle != taille) {
            taille = nouvelle
            post { surfaceTexture?.let(::preparer) }
        }
        rendu.onFrame(image)
    }

    /** [coins] : place des coins de l'image dans la vue, à partir du haut gauche. Null la cache. */
    fun placer(coins: FloatArray?) {
        alpha = if (coins == null) 0f else 1f
        if (width == 0 || height == 0 || coins == null) return
        val (l, h) = width.toFloat() to height.toFloat()
        setTransform(Matrix().apply { setPolyToPoly(floatArrayOf(0f, 0f, l, 0f, l, h, 0f, h), 0, coins, 0, 4) })
        invalidate()
    }

    fun liberer() = rendu.release()

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, largeur: Int, hauteur: Int) = preparer(surface)

    // La vue impose sa taille à la surface : celle de l'image est rétablie.
    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, largeur: Int, hauteur: Int) = preparer(surface)

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        rendu.releaseEglSurface { surface.release() }
        return false
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = imageAffichee()

    private fun preparer(surface: SurfaceTexture) {
        val (largeur, hauteur) = taille
        if (largeur == 0) return
        rendu.releaseEglSurface {
            surface.setDefaultBufferSize(largeur, hauteur)
            rendu.createEglSurface(surface)
        }
    }
}
