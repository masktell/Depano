package depano.gestes

import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SalleTest {
    private val vue = Vue(1080f, 2400f, 1920, 1080, marge = 15f)
    private val salle = Salle(vue)

    private fun coins() = assertNotNull(salle.coins()).toList()

    private fun proches(attendu: List<Float>, obtenu: List<Float>) =
        attendu.zip(obtenu).forEach { (a, b) -> assertTrue(abs(a - b) < 0.1f, "$attendu / $obtenu") }

    /** Haut gauche, haut droit, bas droit, bas gauche. */
    private fun image(): List<Float> {
        val (d, b) = vue.gauche + 1920 * vue.echelle to vue.haut + 1080 * vue.echelle
        return listOf(vue.gauche, vue.haut, d, vue.haut, d, b, vue.gauche, b)
    }

    @Test
    fun face_a_l_ecran() {
        proches(image(), coins())
        vue.zoomer(3f, 200f, 1100f)
        proches(image(), coins())
    }

    @Test
    fun la_salle_suit_le_doigt() {
        val avant = coins()
        salle.tourner(80f, 0f)
        val apres = coins()
        assertTrue(apres[0] > avant[0] + 40 && apres[2] > avant[2] + 40)
        // Le bord le plus loin paraît plus petit.
        assertTrue(abs((apres[7] - apres[1]) - (apres[5] - apres[3])) > 5)
        salle.tourner(-80f, 60f)
        assertTrue(coins()[1] > avant[1] + 40)
    }

    @Test
    fun retour_face_a_l_ecran() {
        val avant = coins()
        salle.tourner(300f, 200f)
        salle.revenir(0.5f)
        assertTrue(salle.tournee)
        salle.revenir(0f)
        assertTrue(!salle.tournee)
        proches(avant, coins())
    }

    @Test
    fun limites() {
        salle.tourner(1_000_000f, 1_000_000f)
        assertTrue(salle.lacet <= PI.toFloat() && salle.tangage < 1f)
        assertNull(salle.coins()) // l'écran est derrière
    }

    @Test
    fun projection_identique_a_celle_des_coins() {
        salle.tourner(120f, -70f)
        val m = salle.projection()
        val coins = coins()
        val p = salle.coinsDansLaSalle()
        for (i in 0..3) {
            val (x, y, z) = Triple(p[3 * i], p[3 * i + 1], p[3 * i + 2])
            fun ligne(l: Int) = m[l] * x + m[4 + l] * y + m[8 + l] * z + m[12 + l]
            assertEquals(coins[2 * i], (ligne(0) / ligne(3) + 1) / 2 * 1080f, 0.1f)
            assertEquals(coins[2 * i + 1], (1 - ligne(1) / ligne(3)) / 2 * 2400f, 0.1f)
        }
    }

    @Test
    fun salle_cachee_par_l_ecran() {
        assertTrue(salle.visible)
        vue.zoomer(6f, 540f, 1200f)
        assertTrue(!salle.visible)
    }
}
