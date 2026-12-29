package depano.proche

import android.content.Context
import android.graphics.Rect
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import kotlin.math.abs

/** Où est le bandeau : écart au milieu de l'écran, et au haut de la partie libre. */
data class Place(val x: Int = 0, val y: Int = 0)

/** Garde le bandeau entier dans la partie libre de l'écran. */
fun Place.dans(largeur: Int, hauteur: Int, bandeauLargeur: Int, bandeauHauteur: Int): Place {
    val cote = ((largeur - bandeauLargeur) / 2).coerceAtLeast(0)
    return Place(x.coerceIn(-cote, cote), y.coerceIn(0, (hauteur - bandeauHauteur).coerceAtLeast(0)))
}

/** Suit le doigt, même parti du bouton : un appui simple reste un appui. */
class BandeauGlissant(context: Context, private val deplace: (Place) -> Unit) : LinearLayout(context) {
    private val seuil = ViewConfiguration.get(context).scaledTouchSlop
    /** Tout en bas, Android prend le doigt pour le geste de retour à l'accueil. */
    private val marge = (48 * resources.displayMetrics.density).toInt()
    private val libre = Rect()
    private var depart = Place()
    private var doigtX = 0f
    private var doigtY = 0f
    private var glisse = false

    override fun onInterceptTouchEvent(e: MotionEvent) = suivre(e)

    override fun onTouchEvent(e: MotionEvent): Boolean {
        suivre(e)
        return true
    }

    private fun suivre(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                glisse = false
                doigtX = e.rawX
                doigtY = e.rawY
                // Relu à chaque fois : l'écran a pu tourner depuis.
                getWindowVisibleDisplayFrame(libre)
                val coin = IntArray(2).also(::getLocationOnScreen)
                depart = Place(coin[0] + width / 2 - libre.centerX(), coin[1] - libre.top)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - doigtX
                val dy = e.rawY - doigtY
                if (abs(dx) > seuil || abs(dy) > seuil) glisse = true
                if (glisse) placer(Place(depart.x + dx.toInt(), depart.y + dy.toInt()).dans(libre.width(), libre.height() - marge, width, height))
            }
        }
        return glisse
    }

    private fun placer(place: Place) {
        val reglage = layoutParams as WindowManager.LayoutParams
        if (reglage.x == place.x && reglage.y == place.y) return
        reglage.x = place.x
        reglage.y = place.y
        context.getSystemService(WindowManager::class.java).updateViewLayout(this, reglage)
        deplace(place)
    }
}
