package depano.gestes

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Point de vue dans la salle de supervision. L'écran du PC y occupe exactement la place donnée par [vue] :
 * agrandir l'image revient à s'en approcher. Repère de l'aidant : X à droite, Y en haut, Z vers l'arrière,
 * l'écran étant dans le plan Z = -1.
 */
class Salle(val vue: Vue) {
    /** Angles dont la salle a tourné, en radians. */
    var lacet = 0f
        private set
    var tangage = 0f
        private set

    /** Déplacement de toute la vue, en pixels, quand l'aidant regarde le smartphone. */
    private var decalageX = 0f
    private var decalageY = 0f

    val tournee get() = lacet != 0f || tangage != 0f

    /** Faux quand l'écran du PC cache toute la salle. */
    val visible
        get() = tournee || vue.gauche > 0 || vue.haut > 0 ||
            vue.gauche + vue.largeur < vue.largeurVue || vue.haut + vue.hauteur < vue.hauteurVue

    /** Pixels par unité, à la distance de l'écran. */
    val echelle get() = vue.largeur / LARGEUR_ECRAN

    /** La salle suit le doigt. */
    fun tourner(dx: Float, dy: Float) {
        val pas = 1 / (vue.largeurVue / LARGEUR_ECRAN)
        lacet = (lacet + dx * pas).coerceIn(-LACET_MAXIMUM, LACET_MAXIMUM)
        tangage = (tangage + dy * pas).coerceIn(-TANGAGE_MAXIMUM, TANGAGE_MAXIMUM)
    }

    /** Garde la part [reste] de la rotation : 0 remet l'aidant face à l'écran. */
    fun revenir(reste: Float) = orienter(lacet * reste, tangage * reste)

    fun orienter(lacet: Float, tangage: Float) {
        this.lacet = lacet
        this.tangage = tangage
    }

    /** Recule et tourne la salle, la part [part] du chemin : à 1, l'ordinateur n'est plus qu'en haut de la vue. */
    fun presenter(part: Float) {
        vue.rapprocher(1 - (1 - ZOOM_PRESENTATION) * part)
        orienter(LACET_PRESENTATION * part, TANGAGE_PRESENTATION * part)
        decalageX = 0f
        decalageY = 0f
        if (part == 0f) return
        val (x, y) = placer(0f, 0f) ?: return
        decalageX = vue.largeurVue * (.5f + (ORDINATEUR_X - .5f) * part) - x
        decalageY = vue.hauteurVue * (.5f + (ORDINATEUR_Y - .5f) * part) - y
    }

    /** Place dans la vue du smartphone posé au pied de l'écran, un peu élargie pour le doigt. Null s'il est derrière l'aidant. */
    fun smartphone(): Cadre? {
        val coins = SMARTPHONE.map { (a, b) -> placer(a, b) ?: return null }
        val marge = vue.largeurVue * .02f
        return Cadre(coins.minOf { it.first } - marge, coins.minOf { it.second } - marge, coins.maxOf { it.first } + marge, coins.maxOf { it.second } + marge)
    }

    /** Place dans la vue, en pixels, d'une direction de la salle. Null si elle n'est pas devant l'aidant. */
    private fun placer(x: Float, y: Float): Pair<Float, Float>? {
        val m = projection()
        fun ligne(l: Int) = m[l] * x + m[4 + l] * y - m[8 + l]
        val w = ligne(3)
        return if (w < 0.05f) null else (ligne(0) / w + 1) / 2 * vue.largeurVue to (1 - ligne(1) / w) / 2 * vue.hauteurVue
    }

    /** Matrice 4 × 4 par colonnes, du repère de l'aidant vers l'image d'OpenGL. */
    fun projection(): FloatArray {
        val r = rotation()
        val (cx, cy) = vue.gauche + vue.largeur / 2 + decalageX to vue.haut + vue.hauteur / 2 + decalageY
        val (ex, ey) = 2 * echelle / vue.largeurVue to 2 * echelle / vue.hauteurVue
        val (dx, dy) = 2 * cx / vue.largeurVue - 1 to 1 - 2 * cy / vue.hauteurVue
        val m = FloatArray(16)
        for (c in 0..2) {
            val w = -r[6 + c]
            m[4 * c] = ex * r[c] + dx * w
            m[4 * c + 1] = ey * r[3 + c] + dy * w
            m[4 * c + 3] = w
        }
        return m
    }

    /** Coins de l'image du PC, dans l'ordre haut gauche, haut droit, bas droit, bas gauche. */
    fun coinsDansLaSalle(): FloatArray {
        val (x, y) = LARGEUR_ECRAN / 2 to vue.hauteur / echelle / 2
        return floatArrayOf(-x, y, -1f, x, y, -1f, x, -y, -1f, -x, -y, -1f)
    }

    /** Place de ces coins dans la vue, en pixels. Null si l'écran n'est plus entièrement devant l'aidant. */
    fun coins(): FloatArray? {
        val m = projection()
        val p = coinsDansLaSalle()
        val coins = FloatArray(8)
        for (i in 0..3) {
            fun ligne(l: Int) = m[l] * p[3 * i] + m[4 + l] * p[3 * i + 1] + m[8 + l] * p[3 * i + 2]
            val w = ligne(3)
            if (w < 0.05f) return null
            coins[2 * i] = (ligne(0) / w + 1) / 2 * vue.largeurVue
            coins[2 * i + 1] = (1 - ligne(1) / w) / 2 * vue.hauteurVue
        }
        return coins
    }

    /** Trois lignes : d'abord autour de la verticale de la salle, puis vers le haut ou le bas. */
    private fun rotation(): FloatArray {
        val (c, s) = cos(lacet) to -sin(lacet)
        val (uy, uz) = cos(INCLINAISON) to sin(INCLINAISON)
        val a = floatArrayOf(
            c, -uz * s, uy * s,
            uz * s, c + uy * uy * (1 - c), uy * uz * (1 - c),
            -uy * s, uy * uz * (1 - c), c + uz * uz * (1 - c),
        )
        val (ct, st) = cos(tangage) to -sin(tangage)
        return FloatArray(9) { i ->
            val k = i % 3
            when (i / 3) {
                0 -> a[k]
                1 -> ct * a[3 + k] - st * a[6 + k]
                else -> st * a[3 + k] + ct * a[6 + k]
            }
        }
    }

    companion object {
        /** Mêmes valeurs que dans salle/salle.py : largeur de l'écran divisée par sa distance, et regard vers le bas. */
        const val LARGEUR_ECRAN = 0.53f / 0.73f
        private const val INCLINAISON = (14 * PI / 180).toFloat()
        /** Coins du smartphone posé dans la salle. */
        private val SMARTPHONE = listOf(.2148f to -.3959f, .3083f to -.4049f, .3321f to -.6062f, .2212f to -.5923f)
        private const val ZOOM_PRESENTATION = 0.5f
        private const val LACET_PRESENTATION = 0.20f
        private const val TANGAGE_PRESENTATION = -0.05f
        private const val ORDINATEUR_X = 0.36f
        private const val ORDINATEUR_Y = 0.068f
        private const val LACET_MAXIMUM = PI.toFloat()
        private const val TANGAGE_MAXIMUM = 0.9f
    }
}
