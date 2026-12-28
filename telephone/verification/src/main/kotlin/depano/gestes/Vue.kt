package depano.gestes

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Pixel de l'écran du PC. */
data class Position(val x: Int, val y: Int)

/** Place de l'écran du PC dans la vue du téléphone, avec son zoom. */
class Vue(
    largeurVue: Float,
    hauteurVue: Float,
    private var largeurEcran: Int,
    private var hauteurEcran: Int,
    /** Place gardée pour les bordures de l'écran, de chaque côté. */
    val marge: Float = 0f,
) {
    private var ecran = 1

    var largeurVue = largeurVue
        private set
    var hauteurVue = hauteurVue
        private set

    var zoom = 1f
        private set

    /** Hauteur des boutons posés sur le bas de la vue. */
    var reserveBas = 0f
        private set

    /** Coin de l'image, dans la vue. */
    var gauche = 0f
        private set
    var haut = 0f
        private set

    /** Taille d'un pixel du PC, dans la vue. */
    val echelle get() = min((largeurVue - 2 * marge) / largeurEcran, (hauteurVue - 2 * marge) / hauteurEcran) * zoom
    val largeur get() = largeurEcran * echelle
    val hauteur get() = hauteurEcran * echelle

    init {
        centrer()
    }

    fun reserver(hauteur: Float) {
        reserveBas = hauteur
        borner()
    }

    /** Renvoie null hors de l'image. */
    fun versEcran(x: Float, y: Float): Position? {
        val px = floor((x - gauche) / echelle).toInt()
        val py = floor((y - haut) / echelle).toInt()
        return if (px in 0..<largeurEcran && py in 0..<hauteurEcran) Position(px, py) else null
    }

    fun versEcranLePlusProche(x: Float, y: Float) = Position(
        floor((x - gauche) / echelle).toInt().coerceIn(0, largeurEcran - 1),
        floor((y - haut) / echelle).toInt().coerceIn(0, hauteurEcran - 1),
    )

    /** Le point [x], [y] de la vue reste sur le même pixel du PC, sauf au bord de l'image. */
    fun zoomer(facteur: Float, x: Float, y: Float) {
        val (px, py) = (x - gauche) / echelle to (y - haut) / echelle
        zoom = (zoom * facteur).coerceIn(ZOOM_MINIMUM, ZOOM_MAXIMUM)
        placer(px, py, x, y)
    }

    /** Donne au zoom la valeur [cible], autour du centre de la vue. */
    fun rapprocher(cible: Float) = zoomer(cible / zoom, largeurVue / 2, hauteurVue / 2)

    fun glisser(dx: Float, dy: Float) {
        gauche += dx
        haut += dy
        borner()
    }

    /** Rotation du téléphone ou ouverture du clavier : le centre et le zoom sont conservés. */
    fun redimensionner(largeur: Float, hauteur: Float) {
        val (px, py) = (largeurVue / 2 - gauche) / echelle to (hauteurVue / 2 - haut) / echelle
        largeurVue = largeur
        hauteurVue = hauteur
        placer(px, py, largeur / 2, hauteur / 2)
    }

    fun changerEcran(numero: Int, largeur: Int, hauteur: Int) {
        if (numero == ecran && largeur == largeurEcran && hauteur == hauteurEcran) return
        ecran = numero
        largeurEcran = largeur
        hauteurEcran = hauteur
        zoom = 1f
        centrer()
    }

    private fun placer(px: Float, py: Float, x: Float, y: Float) {
        gauche = x - px * echelle
        haut = y - py * echelle
        borner()
    }

    private fun centrer() {
        gauche = (largeurVue - largeur) / 2
        haut = (hauteurVue - hauteur) / 2
        borner()
    }

    /** L'image est centrée si elle tient dans la vue, sinon elle la remplit. Son bas peut toujours monter au-dessus des boutons. */
    private fun borner() {
        gauche = borner(gauche, largeurVue - largeurEcran * echelle, 0f)
        haut = borner(haut, hauteurVue - hauteurEcran * echelle, reserveBas)
    }

    private fun borner(origine: Float, reste: Float, reserve: Float) =
        if (reste >= 2 * (marge + reserve) - 0.01f) reste / 2 else max(reste - marge - reserve, min(max(marge, reste / 2), origine))

    private companion object {
        /** Sous 1, l'aidant s'éloigne de l'écran et voit la salle, le temps du geste. */
        const val ZOOM_MINIMUM = 0.45f
        const val ZOOM_MAXIMUM = 6f
    }
}
