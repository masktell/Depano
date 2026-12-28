package depano.gestes

import kotlin.test.Test
import kotlin.test.assertEquals

class SaisieTest {
    private val envoyes = mutableListOf<String>()
    private val saisie = Saisie(Gestes(Vue(1f, 1f, 1, 1), 1f, 1f) { envoyes += it })
    private val effacer = listOf("""{"t":"touche","c":8,"bas":true}""", """{"t":"touche","c":8,"bas":false}""")
    private fun texte(v: String) = """{"t":"texte","v":"$v"}"""

    @Test
    fun lettres_ajoutees_puis_effacees() {
        saisie.changer("é")
        saisie.changer("ét")
        saisie.changer("é")
        assertEquals(listOf(texte("é"), texte("t")) + effacer, envoyes)
    }

    @Test
    fun mot_corrige_par_le_clavier() {
        saisie.changer("bonjuor")
        envoyes.clear()
        saisie.changer("bonjour ")
        assertEquals(effacer + effacer + effacer + texte("our "), envoyes)
    }

    @Test
    fun emoji_efface_en_une_fois() {
        saisie.changer("a😀")
        envoyes.clear()
        saisie.changer("a😁")
        assertEquals(effacer + texte("😁"), envoyes)
    }

    @Test
    fun champ_vide_apres_reprise() {
        saisie.changer("abc")
        saisie.reprendre()
        envoyes.clear()
        saisie.changer("d")
        assertEquals(listOf(texte("d")), envoyes)
        saisie.effacerSiVide()
        assertEquals(1, envoyes.size)
        saisie.reprendre()
        saisie.effacerSiVide()
        assertEquals(listOf(texte("d")) + effacer, envoyes)
    }
}
