package depano.aide

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ToucherTest {
    private val gestes = mutableListOf<GesteTactile>()
    private val toucher = Toucher(hauteur = { 2400 }, gestes::add)

    private fun envoyer(vararg actions: String) = actions.forEach { toucher.recevoir(lireAction(it)!!) }

    @Test
    fun un_clic_devient_un_toucher() {
        envoyer("""{"t":"deplacer","x":100,"y":200,"i":1000}""", """{"t":"bouton","b":"gauche","bas":true,"i":1000}""", """{"t":"bouton","b":"gauche","bas":false,"i":1001}""")
        assertEquals(listOf(GesteTactile(listOf(Trait(listOf(Point(100, 200)), 50)))), gestes)
    }

    @Test
    fun un_glissement_garde_son_trajet_et_sa_duree() {
        envoyer(
            """{"t":"deplacer","x":500,"y":1800,"i":0}""", """{"t":"bouton","b":"gauche","bas":true,"i":0}""",
            """{"t":"deplacer","x":500,"y":1500,"i":60}""", """{"t":"deplacer","x":500,"y":900,"i":180}""",
            """{"t":"bouton","b":"gauche","bas":false,"i":200}""",
        )
        assertEquals(listOf(GesteTactile(listOf(Trait(listOf(Point(500, 1800), Point(500, 1500), Point(500, 900)), 200)))), gestes)
    }

    @Test
    fun un_appui_tenu_avant_de_glisser_reste_un_appui_tenu() {
        envoyer(
            """{"t":"deplacer","x":50,"y":50,"i":0}""", """{"t":"bouton","b":"gauche","bas":true,"i":0}""",
            """{"t":"deplacer","x":50,"y":300,"i":700}""", """{"t":"bouton","b":"gauche","bas":false,"i":1000}""",
        )
        assertEquals(
            listOf(GesteTactile(listOf(Trait(listOf(Point(50, 50)), 700), Trait(listOf(Point(50, 50), Point(50, 300)), 300)))), gestes,
        )
    }

    @Test
    fun un_clic_droit_devient_un_appui_long() {
        envoyer("""{"t":"deplacer","x":10,"y":20}""", """{"t":"bouton","b":"droit","bas":true}""", """{"t":"bouton","b":"droit","bas":false}""")
        assertEquals(listOf(GesteTactile(listOf(Trait(listOf(Point(10, 20)), 700)))), gestes)
    }

    @Test
    fun un_cran_de_molette_fait_defiler() {
        envoyer("""{"t":"deplacer","x":10,"y":1200}""", """{"t":"molette","d":-120}""", """{"t":"molette","d":120}""")
        assertEquals(
            listOf(
                GesteTactile(listOf(Trait(listOf(Point(10, 1200), Point(10, 960)), 120))),
                GesteTactile(listOf(Trait(listOf(Point(10, 1200), Point(10, 1440)), 120))),
            ), gestes,
        )
    }

    @Test
    fun rien_ne_part_sans_position_ni_apres_un_abandon() {
        envoyer("""{"t":"bouton","b":"gauche","bas":true}""", """{"t":"bouton","b":"gauche","bas":false}""")
        envoyer("""{"t":"deplacer","x":1,"y":1}""", """{"t":"bouton","b":"gauche","bas":true}""")
        toucher.oublier()
        envoyer("""{"t":"bouton","b":"gauche","bas":false}""")
        assertEquals(emptyList(), gestes)
    }

    @Test
    fun un_geste_ne_dure_jamais_trop_longtemps() {
        envoyer("""{"t":"deplacer","x":1,"y":1,"i":0}""", """{"t":"bouton","b":"gauche","bas":true,"i":0}""", """{"t":"bouton","b":"gauche","bas":false,"i":999999}""")
        assertEquals(10_000, gestes.single().traits.single().duree)
    }

    @Test
    fun messages_refuses() {
        for (m in listOf("", "[]", """{"t":"deplacer","x":1}""", """{"t":"deplacer","x":"1","y":2}""", """{"t":"bouton","b":"milieu","bas":true}""",
            """{"t":"touche","c":999,"bas":true}""", """{"t":"texte","v":""}""", """{"t":"texte","v":"${"a".repeat(1001)}"}""",
            """{"t":"systeme","a":"eteindre"}""", """{"t":"elever"}""", """{"t":"deplacer","x":1,"y":2,"i":-1}""")) assertNull(lireAction(m), m)
        assertEquals(Systeme(BoutonSysteme.RETOUR), lireAction("""{"t":"systeme","a":"retour"}"""))
        assertEquals(Texte("été 😀"), lireAction("""{"t":"texte","v":"été 😀"}"""))
    }

    @Test
    fun les_actions_retardees_par_une_coupure_sont_ecartees() {
        val fraicheur = Fraicheur()
        assertEquals(true, fraicheur.accepter(Deplacer(1, 1, 1000), 5000))
        assertEquals(true, fraicheur.accepter(Deplacer(1, 1, 2000), 7900))
        assertEquals(false, fraicheur.accepter(Deplacer(1, 1, 3000), 9100))
        assertEquals(true, fraicheur.accepter(Bouton(droit = false, bas = false, 3000), 9100))
    }

    @Test
    fun ecrire_et_effacer_au_curseur() {
        assertEquals(Champ("Bon été", 7), Champ("Bon ", 4).inserer("été"))
        assertEquals(Champ("aXd", 2), Champ("abcd", 3, 1).inserer("X"))
        assertEquals(Champ("ab", 2), Champ("ab😀", 4).effacer())
        assertEquals(Champ("ad", 1), Champ("abcd", 1, 3).effacer())
        assertEquals(Champ("ab", 0), Champ("ab", 0).effacer())
        assertEquals(Champ("abc", 3), Champ("ab", -1).inserer("c"))
    }
}
