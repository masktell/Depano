package depano.gestes

import kotlin.math.min

data class Cadre(val gauche: Float, val haut: Float, val droite: Float, val bas: Float) {
    val largeur get() = droite - gauche
    val hauteur get() = bas - haut

    fun contient(x: Float, y: Float) = x in gauche..droite && y in haut..bas
}

/**
 * Place, dans la vue, des images de la main calculées par salle/animation.py. D'abord superposées à la salle, elles sont
 * ensuite ajustées pour que le smartphone tenu en main remplisse la vue, avec une bande en haut pour l'ordinateur.
 */
class Presentation(salle: Salle, part: Float) {
    /** Les images entières. */
    val image: Cadre

    /** Écran du smartphone, une fois arrivé. */
    val ecran: Cadre

    init {
        val vue = salle.vue
        // Les boutons du bas ne cachent pas le smartphone.
        val hauteurLibre = vue.hauteurVue - vue.reserveBas
        val repos = vue.largeur / vue.zoom * LARGEUR_IMAGE
        // Sur un téléphone, les images occupent toute la largeur : leurs côtés, où la main s'arrête, ne se voient pas.
        val pleineLargeur = vue.largeurVue * SMARTPHONE_LARGEUR * PROPORTION <= hauteurLibre * PART_HAUTEUR_MAXIMUM
        val fin = if (pleineLargeur) vue.largeurVue else min(vue.largeurVue, hauteurLibre * PART_HAUTEUR / PROPORTION / SMARTPHONE_LARGEUR)
        val l = repos + (fin - repos) * part
        val (x0, y0) = vue.largeurVue / 2 to vue.hauteurVue / 2
        val bas = hauteurLibre * (1 - ESPACE_BAS) - fin * (SMARTPHONE_LARGEUR * PROPORTION / 2 + CENTRE_Y)
        val y = y0 + (bas - y0) * part
        val h = l * HAUTEUR_IMAGE
        image = Cadre(x0 - l / 2, y - h / 2, x0 + l / 2, y + h / 2)
        val (cx, cy) = x0 + l * CENTRE_X * AVANCEE to y + l * CENTRE_Y * AVANCEE
        val (el, eh) = l * SMARTPHONE_LARGEUR * AVANCEE * ECRAN_LARGEUR / 2 to l * SMARTPHONE_LARGEUR * AVANCEE * ECRAN_HAUTEUR / 2
        ecran = Cadre(cx - el, cy - eh, cx + el, cy + eh)
    }

    companion object {
        /** Instants, en secondes, de salle/animation.py : première image utile, smartphone saisi, smartphone arrivé. */
        const val DEBUT = 0.5f
        const val CONTACT = 0.93f
        const val FIN = 2.7f

        /** Part du trajet accomplie par la salle et par le cadrage à l'instant donné. */
        fun partDuTrajet(instant: Float): Float {
            val t = ((instant - 1.1f) / 1.45f).coerceIn(0f, 1f)
            return t * t * t * (t * (6 * t - 15) + 10)
        }

        /** Opacité de l'écran de veille de l'ordinateur : complète avant que le smartphone arrive. */
        fun veille(instant: Float): Float {
            val t = ((instant - CONTACT) / .8f).coerceIn(0f, 1f)
            return t * t * (3 - 2 * t)
        }

        // Mêmes valeurs que dans salle/animation.py, en parts de la largeur des images.
        private const val LARGEUR_IMAGE = 1080f / 1053f
        private const val HAUTEUR_IMAGE = 20f / 9f
        private const val SMARTPHONE_LARGEUR = 0.80f
        private const val PROPORTION = 0.1612f / 0.0772f
        private const val CENTRE_X = -0.002f / 0.0772f * SMARTPHONE_LARGEUR
        private const val CENTRE_Y = 0.0135f / 0.0772f * SMARTPHONE_LARGEUR

        /** L'écran est un peu plus près de l'aidant que le milieu du smartphone. */
        private const val AVANCEE = 1.0201f
        private const val ECRAN_LARGEUR = 0.070f / 0.0772f
        private const val ECRAN_HAUTEUR = 0.152f / 0.0772f

        private const val PART_HAUTEUR = 0.83f
        private const val PART_HAUTEUR_MAXIMUM = 0.93f
        private const val ESPACE_BAS = 0.018f
    }
}
