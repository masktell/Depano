package depano.gestes

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PresentationTest {
    private val vues = listOf(1080f to 2177f, 1080f to 2400f, 1440f to 2560f, 1600f to 2400f, 2177f to 1080f)

    private fun salle(largeur: Float, hauteur: Float) = Salle(Vue(largeur, hauteur, 1920, 1080, marge = 15f))

    @Test
    fun le_smartphone_se_touche_a_sa_place() {
        val s = assertNotNull(salle(1080f, 2177f).smartphone())
        assertTrue(s.contient(925f, 1810f))
        assertFalse(s.contient(540f, 1088f))
        assertFalse(s.contient(300f, 1810f))
    }

    @Test
    fun la_main_part_de_l_echelle_de_la_salle() {
        val s = salle(1080f, 2177f)
        val c = Presentation(s, 0f).image
        assertEquals(s.vue.largeurVue / 2, (c.gauche + c.droite) / 2, .1f)
        assertEquals(s.vue.hauteurVue / 2, (c.haut + c.bas) / 2, .1f)
        assertEquals(1053f / 1080f, s.vue.largeur / c.largeur, .001f)
    }

    @Test
    fun a_la_fin_le_smartphone_tient_dans_la_vue_et_laisse_voir_l_ordinateur() {
        for ((l, h) in vues) {
            val s = salle(l, h)
            s.presenter(1f)
            val e = Presentation(s, 1f).ecran
            assertTrue(e.gauche > 0 && e.droite < l && e.haut > .05f * h && e.bas < h, "$l × $h : $e")
            assertTrue(e.hauteur > .7f * h || e.largeur > .7f * l, "$l × $h : $e")
            val coins = assertNotNull(s.coins())
            val (x, y) = (coins[0] + coins[4]) / 2 to (coins[1] + coins[5]) / 2
            assertTrue(x in 0f..l && y in 0f..<e.haut, "$l × $h : ordinateur en $x, $y sous $e")
        }
    }

    @Test
    fun la_main_n_est_jamais_coupee_sur_les_cotes_d_un_telephone() {
        // Vues avec et sans la barre de boutons d'une séance.
        for (h in listOf(1945f, 1990f, 2110f, 2177f, 2400f)) {
            val image = Presentation(salle(1080f, h), 1f).image
            assertTrue(image.gauche <= .5f && image.droite >= 1079.5f, "1080 × $h : $image")
        }
    }

    @Test
    fun la_salle_tourne_puis_revient_exactement() {
        val s = salle(1080f, 2177f)
        val avant = assertNotNull(s.coins()).toList()
        s.presenter(1f)
        assertTrue(s.tournee)
        s.presenter(0f)
        assertFalse(s.tournee)
        avant.zip(assertNotNull(s.coins()).toList()).forEach { (a, b) -> assertTrue(abs(a - b) < .1f) }
    }

    @Test
    fun la_salle_ne_bouge_pas_avant_que_le_smartphone_quitte_le_bureau() {
        assertEquals(0f, Presentation.partDuTrajet(Presentation.CONTACT))
        assertEquals(1f, Presentation.partDuTrajet(Presentation.FIN))
    }

    @Test
    fun l_ordinateur_se_met_en_veille_quand_le_smartphone_est_pris() {
        assertEquals(0f, Presentation.veille(0f))
        assertEquals(0f, Presentation.veille(Presentation.CONTACT))
        assertEquals(1f, Presentation.veille(Presentation.FIN))
    }

    @Test
    fun le_smartphone_tenu_en_main_reste_au_dessus_de_la_barre() {
        val s = salle(1080f, 2177f)
        s.vue.reserver(187f)
        assertEquals(Presentation(salle(1080f, 1990f), 1f).ecran, Presentation(s, 1f).ecran)
    }
}
