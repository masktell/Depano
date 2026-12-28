package depano.application

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import depano.gestes.Gestes
import depano.gestes.Salle
import depano.gestes.Vue
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Du doigt posé sur l'écran aux actions envoyées. La vue et l'écran du PC font 800 pixels sur 600. */
class GestesEcranTest {
    @get:Rule
    val ecran = createComposeRule()
    private val envoyes = mutableListOf<String>()
    private val vue = Vue(800f, 600f, 800, 600)

    private fun jouer(geste: TouchInjectionScope.() -> Unit): List<String> {
        ecran.setContent {
            val vibration = LocalHapticFeedback.current
            val taille = with(LocalDensity.current) { 800.toDp() to 600.toDp() }
            Box(
                Modifier.requiredSize(taille.first, taille.second).testTag("vue").pointerInput(Unit) {
                    suivreGestes(Gestes(vue, viewConfiguration.touchSlop, 40f) { envoyes += it }, vibration) {}
                },
            )
        }
        ecran.onNodeWithTag("vue").performTouchInput(geste)
        ecran.waitForIdle()
        return envoyes.map { it.replace(Regex(""""(t|bas|[xybd])":|[{}"]"""), "") }
    }

    private val point = Offset(200f, 300f)

    @Test
    fun toucher() = assertEquals(listOf("deplacer,200,300", "bouton,gauche,true", "bouton,gauche,false"), jouer { click(point) })

    @Test
    fun appui_long() =
        assertEquals(listOf("deplacer,200,300", "bouton,droit,true", "bouton,droit,false"), jouer { longClick(point) })

    @Test
    fun appui_long_puis_glisser() {
        val actions = jouer {
            down(point)
            advanceEventTime(1000)
            moveTo(Offset(400f, 300f))
            up()
        }
        assertEquals(listOf("deplacer,200,300", "bouton,gauche,true", "deplacer,400,300", "bouton,gauche,false"), actions)
    }

    @Test
    fun toucher_annule() = assertTrue(jouer { down(point); cancel() }.isEmpty())

    @Test
    fun appui_long_annule() = assertTrue(jouer { down(point); advanceEventTime(1000); move(); cancel() }.isEmpty())

    @Test
    fun glisser_annule_relache_le_bouton() {
        val actions = jouer {
            down(point)
            advanceEventTime(1000)
            moveTo(Offset(400f, 300f))
            cancel()
        }
        assertEquals("bouton,gauche,false", actions.last())
    }

    @Test
    fun pincer_ne_clique_pas() {
        val actions = jouer { pinch(Offset(380f, 300f), Offset(200f, 300f), Offset(420f, 300f), Offset(600f, 300f)) }
        assertTrue(actions.isEmpty())
        assertTrue(vue.zoom > 1.5f)
    }

    @Test
    fun defiler_a_deux_doigts() {
        val actions = jouer {
            down(0, Offset(300f, 200f))
            down(1, Offset(500f, 200f))
            repeat(10) {
                updatePointerBy(0, Offset(0f, 20f))
                updatePointerBy(1, Offset(0f, 20f))
                move()
            }
            up(0)
            up(1)
        }
        assertEquals(listOf("deplacer,400,200") + List(5) { "molette,120" }, actions)
        assertEquals(1f, vue.zoom)
    }

    @Test
    fun doigt_autour_de_l_ecran() {
        val vue = Vue(800f, 1600f, 800, 600, 10f)
        val salle = Salle(vue)
        var lacetMaximum = 0f
        ecran.setContent {
            val vibration = LocalHapticFeedback.current
            val portee = rememberCoroutineScope()
            val taille = with(LocalDensity.current) { 800.toDp() to 1600.toDp() }
            Box(
                Modifier.requiredSize(taille.first, taille.second).testTag("vue").pointerInput(Unit) {
                    val rotation = Rotation(salle, portee) { lacetMaximum = maxOf(lacetMaximum, salle.lacet) }
                    suivreGestes(Gestes(vue, viewConfiguration.touchSlop, 40f) { envoyes += it }, vibration, { vue.versEcran(it.x, it.y) == null }, rotation) {}
                },
            )
        }
        ecran.onNodeWithTag("vue").performTouchInput {
            down(Offset(200f, 100f))
            advanceEventTime(1000)
            repeat(10) { moveBy(Offset(30f, 0f)) }
            up()
            click(Offset(200f, 100f))
        }
        ecran.waitForIdle()
        assertTrue(lacetMaximum > 0.1f)
        assertTrue(!salle.tournee)
        assertTrue(envoyes.isEmpty())
    }

    @Test
    fun eloignement_annule_au_relachement() {
        val vue = Vue(800f, 1600f, 800, 600, 10f)
        val salle = Salle(vue)
        var zoomMinimum = 1f
        ecran.setContent {
            val vibration = LocalHapticFeedback.current
            val portee = rememberCoroutineScope()
            val taille = with(LocalDensity.current) { 800.toDp() to 1600.toDp() }
            Box(
                Modifier.requiredSize(taille.first, taille.second).testTag("vue").pointerInput(Unit) {
                    val rotation = Rotation(salle, portee) {}
                    suivreGestes(Gestes(vue, viewConfiguration.touchSlop, 40f) { envoyes += it }, vibration, { vue.versEcran(it.x, it.y) == null }, rotation) {
                        zoomMinimum = minOf(zoomMinimum, vue.zoom)
                    }
                },
            )
        }
        fun pincer(depart: Float, pas: Float) {
            ecran.onNodeWithTag("vue").performTouchInput {
                down(0, Offset(400f - depart, 800f))
                down(1, Offset(400f + depart, 800f))
                repeat(10) {
                    updatePointerBy(0, Offset(-pas, 0f))
                    updatePointerBy(1, Offset(pas, 0f))
                    move()
                }
                up(0)
                up(1)
            }
            ecran.waitForIdle()
        }
        pincer(350f, -20f)
        assertTrue(zoomMinimum < 0.7f)
        assertEquals(1f, vue.zoom)
        // Un agrandissement reste après le geste.
        pincer(100f, 20f)
        assertTrue(vue.zoom > 1.5f)
        assertTrue(envoyes.isEmpty())
    }

    @Test
    fun action_datee() {
        val datee = JSONObject(dater("""{"t":"texte","v":"é\"\n"}""", 123456789012))
        assertEquals("é\"\n", datee.getString("v"))
        assertEquals(123456789012, datee.getLong("i"))
    }

    @Test
    fun coupure_n_accumule_pas_les_actions() {
        val (appui, relachement) = """{"t":"touche","c":17,"bas":true}""" to """{"t":"touche","c":17,"bas":false}"""
        assertTrue(estTransmise(EtatSeance.EnCours, appui))
        assertTrue(!estTransmise(EtatSeance.Reconnexion, appui))
        assertTrue(!estTransmise(EtatSeance.Reconnexion, """{"t":"texte","v":"\"bas\":false"}"""))
        assertTrue(estTransmise(EtatSeance.Reconnexion, relachement))
    }
}
