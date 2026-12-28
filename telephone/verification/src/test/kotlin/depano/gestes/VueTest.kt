package depano.gestes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class VueTest {
    private fun vues() = mapOf(
        "portrait" to Vue(1080f, 2400f, 1920, 1200),
        "paysage" to Vue(2400f, 1080f, 1920, 1200),
    )

    @Test
    fun coins_de_l_ecran() {
        for ((nom, vue) in vues()) {
            val (g, h) = vue.gauche to vue.haut
            val (d, b) = g + 1920 * vue.echelle - 0.1f to h + 1200 * vue.echelle - 0.1f
            assertEquals(Position(0, 0), vue.versEcran(g, h), nom)
            assertEquals(Position(1919, 0), vue.versEcran(d, h), nom)
            assertEquals(Position(0, 1199), vue.versEcran(g, b), nom)
            assertEquals(Position(1919, 1199), vue.versEcran(d, b), nom)
        }
    }

    @Test
    fun bandes_noires() {
        val (portrait, paysage) = vues().values.toList()
        assertEquals(0f, portrait.gauche)
        assertNull(portrait.versEcran(500f, portrait.haut - 1))
        assertNull(portrait.versEcran(500f, 2399f))
        assertEquals(0f, paysage.haut)
        assertNull(paysage.versEcran(paysage.gauche - 1, 500f))
        assertEquals(Position(0, 0), portrait.versEcranLePlusProche(-50f, 0f))
        assertEquals(Position(1919, 1199), portrait.versEcranLePlusProche(5000f, 5000f))
    }

    @Test
    fun zoom_et_deplacement() {
        val vue = Vue(2400f, 1080f, 1920, 1200)
        val avant = assertNotNull(vue.versEcran(1300f, 500f))
        vue.zoomer(3f, 1300f, 500f)
        assertEquals(avant, vue.versEcran(1300f, 500f))
        assertEquals(3f, vue.zoom)
        vue.zoomer(10f, 1300f, 500f)
        assertEquals(6f, vue.zoom)
        assertEquals(avant, vue.versEcran(1300f, 500f))

        vue.glisser(100_000f, 100_000f)
        assertEquals(Position(0, 0), vue.versEcran(0f, 0f))
        vue.glisser(-100_000f, -100_000f)
        assertEquals(Position(1919, 1199), vue.versEcran(2399.9f, 1079.9f))

        vue.zoomer(0.01f, 0f, 0f)
        assertEquals(0.45f, vue.zoom)
        assertEquals(2400f - vue.largeur, 2 * vue.gauche, 0.01f)
        assertEquals(1080f - vue.hauteur, 2 * vue.haut, 0.01f)
        vue.rapprocher(1f)
        assertEquals(1f, vue.zoom)
        assertEquals(Vue(2400f, 1080f, 1920, 1200).gauche, vue.gauche)
        vue.glisser(50f, 50f)
        assertEquals(0f, vue.haut)
    }

    @Test
    fun rotation_et_changement_d_ecran() {
        val vue = Vue(1080f, 2400f, 1920, 1200)
        vue.zoomer(4f, 540f, 1200f)
        vue.redimensionner(2400f, 1080f)
        assertEquals(4f, vue.zoom)
        assertEquals(Position(960, 600), vue.versEcran(1200.1f, 540.1f))
        vue.changerEcran(1, 800, 600)
        assertEquals(1f, vue.zoom)
        assertEquals(Position(400, 300), vue.versEcran(1200.1f, 540.1f))
    }

    @Test
    fun nouvel_ecran() {
        val vue = Vue(1920f, 1200f, 1920, 1200)
        vue.zoomer(3f, 0f, 0f)
        vue.changerEcran(1, 1920, 1200)
        assertEquals(3f, vue.zoom)
        vue.changerEcran(2, 1920, 1200)
        assertEquals(1f, vue.zoom)
    }

    @Test
    fun marge_pour_les_bordures() {
        val vue = Vue(1080f, 2400f, 1920, 1080, marge = 15f)
        assertEquals(15f, vue.gauche, 0.01f)
        assertEquals(1050f, 1920 * vue.echelle, 0.01f)
        vue.zoomer(6f, 540f, 1200f)
        vue.glisser(100_000f, 100_000f)
        assertEquals(15f, vue.gauche, 0.01f)
        assertEquals(15f, vue.haut, 0.01f)
        vue.glisser(-100_000f, -100_000f)
        assertEquals(1065f, vue.gauche + 1920 * vue.echelle, 0.1f)
    }

    @Test
    fun la_barre_de_boutons_ne_cache_pas_le_bas_de_l_image() {
        val vue = Vue(1000f, 600f, 1000, 600)
        vue.reserver(100f)
        assertEquals(0f, vue.haut)
        vue.glisser(0f, -500f)
        assertEquals(-100f, vue.haut)
        vue.zoomer(2f, 0f, 0f)
        vue.glisser(0f, -5000f)
        assertEquals(600f - 1200f - 100f, vue.haut)
        // Une image qui laisse assez de place reste centrée.
        val droite = Vue(1000f, 2000f, 1000, 600)
        droite.reserver(100f)
        droite.glisser(0f, -500f)
        assertEquals(700f, droite.haut)
    }
}
