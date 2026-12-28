package depano.gestes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GestesTest {
    private val envoyes = mutableListOf<String>()
    private val vue = Vue(1920f, 1200f, 1920, 1200)
    private val gestes = Gestes(vue, seuil = 10f, pasMolette = 40f) { envoyes += it }

    private fun deplacer(x: Int, y: Int) = """{"t":"deplacer","x":$x,"y":$y}"""
    private fun bouton(b: String, bas: Boolean) = """{"t":"bouton","b":"$b","bas":$bas}"""
    private fun touche(c: Int, bas: Boolean) = """{"t":"touche","c":$c,"bas":$bas}"""
    private fun molette(d: Int) = """{"t":"molette","d":$d}"""
    private val clicGauche = listOf(bouton("gauche", true), bouton("gauche", false))
    private val clicDroit = listOf(bouton("droit", true), bouton("droit", false))
    private fun verifier(vararg attendus: String) {
        assertEquals(attendus.toList(), envoyes)
        envoyes.clear()
    }

    @Test
    fun toucher() {
        gestes.toucher(100f, 200f, 0)
        verifier(deplacer(100, 200), *clicGauche.toTypedArray())
        gestes.toucher(300f, 200f, 100)
        verifier(deplacer(300, 200), *clicGauche.toTypedArray())
    }

    @Test
    fun toucher_deux_fois() {
        gestes.toucher(100f, 200f, 0)
        gestes.toucher(112f, 195f, 250)
        // Windows n'accepte un double-clic qu'au même endroit.
        verifier(deplacer(100, 200), *clicGauche.toTypedArray(), deplacer(100, 200), *clicGauche.toTypedArray())
        gestes.toucher(112f, 195f, 900)
        verifier(deplacer(112, 195), *clicGauche.toTypedArray())
    }

    @Test
    fun toucher_hors_de_l_image() {
        val etroite = Gestes(Vue(1920f, 3000f, 1920, 1200), 10f, 40f) { envoyes += it }
        etroite.toucher(100f, 10f, 0)
        etroite.appuiLong(100f, 10f)
        etroite.appuiLongGlisse(100f, 1500f)
        etroite.finAppuiLong()
        etroite.debutDeuxDoigts(100f, 10f, 300f)
        etroite.deuxDoigts(100f, 200f, 300f)
        assertTrue(envoyes.isEmpty())
    }

    @Test
    fun appui_long() {
        gestes.appuiLong(100f, 200f)
        gestes.appuiLongGlisse(104f, 203f)
        assertTrue(envoyes.isEmpty())
        gestes.finAppuiLong()
        verifier(deplacer(100, 200), *clicDroit.toTypedArray())
    }

    @Test
    fun appui_long_puis_glisser() {
        gestes.appuiLong(100f, 200f)
        gestes.appuiLongGlisse(150f, 200f)
        gestes.appuiLongGlisse(5000f, 300f)
        gestes.finAppuiLong()
        verifier(deplacer(100, 200), bouton("gauche", true), deplacer(150, 200), deplacer(1919, 300), bouton("gauche", false))
        gestes.finAppuiLong()
        verifier()
    }

    @Test
    fun appui_long_annule() {
        gestes.appuiLong(100f, 200f)
        gestes.annulerAppuiLong()
        verifier()
        gestes.appuiLong(100f, 200f)
        gestes.appuiLongGlisse(150f, 200f)
        gestes.annulerAppuiLong()
        gestes.finAppuiLong()
        verifier(deplacer(100, 200), bouton("gauche", true), deplacer(150, 200), bouton("gauche", false))
    }

    @Test
    fun glisser_un_doigt() {
        vue.zoomer(2f, 0f, 0f)
        gestes.glisser(-100f, -50f)
        assertEquals(-100f to -50f, vue.gauche to vue.haut)
        assertTrue(envoyes.isEmpty())
    }

    @Test
    fun glisser_deux_doigts() {
        gestes.debutDeuxDoigts(500f, 500f, 300f)
        gestes.deuxDoigts(500f, 505f, 302f)
        verifier()
        gestes.deuxDoigts(500f, 590f, 303f)
        verifier(deplacer(500, 500), molette(120), molette(120))
        gestes.deuxDoigts(500f, 500f, 380f)
        verifier(molette(-120), molette(-120))
        assertEquals(1f, vue.zoom)
    }

    @Test
    fun pincer() {
        gestes.debutDeuxDoigts(500f, 500f, 300f)
        gestes.deuxDoigts(500f, 502f, 600f)
        assertEquals(2f, vue.zoom, 0.01f)
        gestes.deuxDoigts(520f, 700f, 600f)
        assertEquals(2f, vue.zoom, 0.01f)
        assertTrue(envoyes.isEmpty())
    }

    @Test
    fun touche_maintenue() {
        gestes.maintenir(Gestes.CTRL)
        assertEquals(setOf(Gestes.CTRL), gestes.maintenues)
        verifier(touche(17, true))
        gestes.touche(46)
        verifier(touche(46, true), touche(46, false), touche(17, false))
        gestes.touche(46)
        verifier(touche(46, true), touche(46, false))

        gestes.maintenir(Gestes.CTRL)
        gestes.maintenir(Gestes.CTRL)
        verifier(touche(17, true), touche(17, false))

        // Ctrl+C depuis le clavier du téléphone.
        gestes.maintenir(Gestes.CTRL)
        gestes.texte("c")
        verifier(touche(17, true), touche(67, true), touche(67, false), touche(17, false))
        assertTrue(gestes.maintenues.isEmpty())
    }

    @Test
    fun oubli_apres_une_coupure() {
        gestes.maintenir(Gestes.CTRL)
        gestes.appuiLong(100f, 100f)
        gestes.appuiLongGlisse(200f, 100f)
        envoyes.clear()
        gestes.oublier()
        assertEquals(emptySet(), gestes.maintenues)
        gestes.appuiLongGlisse(300f, 100f)
        gestes.finAppuiLong()
        gestes.touche(46)
        verifier(touche(46, true), touche(46, false))
    }

    @Test
    fun changement_d_ecran() {
        gestes.appuiLong(100f, 100f)
        gestes.appuiLongGlisse(200f, 100f)
        envoyes.clear()
        gestes.choisirEcran(2)
        verifier(bouton("gauche", false), """{"t":"choisir","n":2}""")

        // Tant que l'autre écran n'est pas affiché, les positions viseraient l'ancien.
        gestes.toucher(100f, 100f, 0)
        gestes.appuiLong(100f, 100f)
        gestes.finAppuiLong()
        gestes.debutDeuxDoigts(500f, 500f, 300f)
        gestes.deuxDoigts(500f, 590f, 300f)
        gestes.ecranAffiche(1, 2)
        gestes.toucher(100f, 100f, 1000)
        verifier()
        gestes.touche(46)
        verifier(touche(46, true), touche(46, false))

        gestes.ecranAffiche(2, 2)
        gestes.toucher(100f, 100f, 2000)
        verifier(deplacer(100, 100), *clicGauche.toTypedArray())
    }

    @Test
    fun ecran_choisi_jamais_affiche() {
        gestes.choisirEcran(2)
        gestes.ecranAffiche(1, 1) // débranché entre-temps
        envoyes.clear()
        gestes.toucher(100f, 100f, 0)
        verifier(deplacer(100, 100), *clicGauche.toTypedArray())
        gestes.choisirEcran(2)
        gestes.abandonnerChoix()
        envoyes.clear()
        gestes.toucher(100f, 100f, 2000)
        verifier(deplacer(100, 100), *clicGauche.toTypedArray())
        gestes.choisirEcran(2)
        gestes.oublier()
        envoyes.clear()
        gestes.toucher(100f, 100f, 4000)
        verifier(deplacer(100, 100), *clicGauche.toTypedArray())
    }

    @Test
    fun elever() {
        gestes.maintenir(Gestes.CTRL)
        envoyes.clear()
        gestes.elever()
        verifier(touche(17, false), """{"t":"elever"}""")
        assertTrue(gestes.maintenues.isEmpty())
    }

    @Test
    fun redemarrer() {
        gestes.redemarrer()
        verifier("""{"t":"redemarrer"}""")
    }

    @Test
    fun clic_avec_touche_maintenue() {
        gestes.maintenir(Gestes.CTRL)
        gestes.toucher(1f, 1f, 0)
        assertEquals(setOf(Gestes.CTRL), gestes.maintenues)
    }

    @Test
    fun texte_du_clavier() {
        gestes.texte("Été à 10 €")
        verifier("""{"t":"texte","v":"Été à 10 €"}""")
        gestes.texte("a\nb")
        verifier("""{"t":"texte","v":"a"}""", touche(13, true), touche(13, false), """{"t":"texte","v":"b"}""")
        gestes.texte("")
        verifier()
        gestes.texte("x".repeat(999) + "😀" + "y")
        verifier("""{"t":"texte","v":"${"x".repeat(999)}"}""", """{"t":"texte","v":"😀y"}""")
    }
}
