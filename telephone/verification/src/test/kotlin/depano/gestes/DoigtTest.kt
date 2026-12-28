package depano.gestes

import kotlin.test.Test
import kotlin.test.assertEquals

class DoigtTest {
    private val envoyes = mutableListOf<String>()
    private val doigt = Doigt(envoyes::add).apply { placer(500f, 1000f, 1080, 2340) }

    @Test
    fun l_image_entiere_est_centree() {
        val cadre = doigt.cadre
        assertEquals(1000f, cadre.hauteur, .01f)
        assertEquals(1080 / 2.34f, cadre.largeur, .01f)
        assertEquals(500 - cadre.droite, cadre.gauche, .01f)
    }

    @Test
    fun un_toucher_part_tel_quel() {
        doigt.poser(250f, 500f)
        doigt.lever()
        assertEquals(listOf("""{"t":"deplacer","x":540,"y":1170}""", """{"t":"bouton","b":"gauche","bas":true}""", """{"t":"bouton","b":"gauche","bas":false}"""), envoyes)
    }

    @Test
    fun un_glissement_s_arrete_au_bord_de_l_ecran() {
        doigt.poser(250f, 500f)
        doigt.bouger(9000f, 500f)
        doigt.lever()
        assertEquals("""{"t":"deplacer","x":1079,"y":1170}""", envoyes[2])
        assertEquals(4, envoyes.size)
    }

    @Test
    fun rien_ne_part_hors_de_l_image_ni_apres_un_abandon() {
        doigt.poser(1f, 500f)
        doigt.bouger(250f, 500f)
        doigt.lever()
        assertEquals(emptyList(), envoyes)
        doigt.poser(250f, 500f)
        doigt.abandonner()
        doigt.lever()
        assertEquals(2, envoyes.size)
    }

    @Test
    fun boutons_du_telephone() {
        doigt.systeme("retour")
        assertEquals(listOf("""{"t":"systeme","a":"retour"}"""), envoyes)
    }
}
