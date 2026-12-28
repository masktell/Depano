package depano.application

import android.graphics.Color as AndroidColor
import android.os.SystemClock
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import depano.gestes.Presentation
import depano.gestes.Salle
import depano.gestes.Vue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SalleSupervisionTest {
    @get:Rule
    val ecran = createAndroidComposeRule<ComponentActivity>()

    private var compositions = 0

    private fun chercher(vue: View): VueSalle? = when (vue) {
        is VueSalle -> vue
        is ViewGroup -> (0 until vue.childCount).firstNotNullOfOrNull { chercher(vue.getChildAt(it)) }
        else -> null
    }

    private fun pixels(): Set<Int> = ecran.runOnUiThread {
        val image = (chercher(ecran.activity.window.decorView) as TextureView).getBitmap(54, 108) ?: return@runOnUiThread emptySet()
        IntArray(54 * 108).also { image.getPixels(it, 0, 54, 0, 0, 54, 108) }.toSet()
    }

    /** Part de l'image couverte par le contenu de l'écran, dessiné par la salle elle-même. */
    private fun partMagenta(): Float = ecran.runOnUiThread {
        val image = (chercher(ecran.activity.window.decorView) as TextureView).getBitmap(54, 108) ?: return@runOnUiThread 0f
        val p = IntArray(54 * 108).also { image.getPixels(it, 0, 54, 0, 0, 54, 108) }
        p.count { AndroidColor.red(it) > 200 && AndroidColor.blue(it) > 200 && AndroidColor.green(it) < 60 } / p.size.toFloat()
    }

    @Test
    fun arrivee_depuis_le_fond_de_la_piece() {
        ecran.mainClock.autoAdvance = false
        ecran.setContent {
            SalleEnAttente(Modifier.fillMaxSize(), arrivee = true) { Box(Modifier.fillMaxSize().background(Color.Magenta)) }
        }
        val parts = mutableListOf<Float>()
        val fin = SystemClock.uptimeMillis() + 15_000
        while ((parts.lastOrNull() ?: 0f) < .2f && SystemClock.uptimeMillis() < fin) {
            ecran.mainClock.advanceTimeByFrame()
            Thread.sleep(16)
            parts += partMagenta()
        }
        val vues = parts.filter { it > 0 }
        assertTrue("$vues", vues.first() < .12f && vues.last() >= .2f && vues.any { it in .12f.. .2f })
        assertTrue("$vues", vues.zipWithNext().all { (avant, apres) -> apres >= avant - .01f })
    }

    @Test
    fun salle_affichee_puis_tournee() {
        ecran.setContent { SalleEnAttente(Modifier.fillMaxSize().testTag("salle")) {
            compositions++
            Box(Modifier.fillMaxSize().background(Color.Magenta)) { Text("Connexion") }
        } }
        ecran.onNodeWithText("Connexion").assertIsDisplayed()
        ecran.waitUntil(10_000) { pixels().size > 200 && partMagenta() > .2f }
        val pleine = partMagenta()
        val avant = compositions
        val salle = ecran.onNodeWithTag("salle")
        salle.performTouchInput {
            down(Offset(centerX, height * .2f))
            repeat(10) { moveBy(Offset(-width * .06f, 0f)) }
        }
        // Ce que montre l'écran du PC tourne avec lui, dans la même image, sans être recomposé.
        ecran.waitUntil(5_000) { partMagenta() in .01f..pleine * .8f }
        assertEquals(avant, compositions)
        assertTrue(pixels().size > 200)
        salle.performTouchInput { up() }
        ecran.onNodeWithText("Connexion").assertIsDisplayed()
        salle.performTouchInput {
            down(0, Offset(width * .1f, height * .2f))
            down(1, Offset(width * .9f, height * .2f))
            repeat(10) {
                updatePointerBy(0, Offset(width * .03f, 0f))
                updatePointerBy(1, Offset(-width * .03f, 0f))
                move()
            }
        }
        assertTrue(pixels().size > 200)
        salle.performTouchInput {
            up(0)
            up(1)
        }
        ecran.onNodeWithText("Connexion").assertIsDisplayed()
    }

    /** Prend le smartphone, ce qui se fait salle chargée, au repos. */
    private fun prendre() {
        ecran.waitUntil(10_000) { pixels().size > 200 && partMagenta() > .2f }
        ecran.onNodeWithTag("salle").performTouchInput {
            val place = checkNotNull(Salle(Vue(width.toFloat(), height.toFloat(), 1920, 1080, marge = 0f)).smartphone())
            click(Offset((place.gauche + place.droite) / 2, (place.haut + place.bas) / 2))
        }
        ecran.waitUntil(15_000) { ecran.onAllNodesWithText("Aider un téléphone").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun afficherLesDeux() {
        var enMain by mutableStateOf(false)
        ecran.setContent {
            SalleEnAttente(Modifier.fillMaxSize().testTag("salle"), enMain = enMain, choisir = { enMain = it }, telephone = { Text("Aider un téléphone") }) {
                Box(Modifier.fillMaxSize().background(Color.Magenta)) { Text("Connexion") }
            }
        }
    }

    @Test
    fun smartphone_pris_puis_repose_en_touchant_l_ordinateur() {
        afficherLesDeux()
        val debut = SystemClock.uptimeMillis()
        prendre()
        assertTrue("Le film a été joué", SystemClock.uptimeMillis() - debut > 1_500)
        ecran.onNodeWithText("Aider un téléphone").assertIsDisplayed()
        // Toucher le smartphone lui-même ne le repose pas.
        ecran.onNodeWithText("Aider un téléphone").performTouchInput { click() }
        ecran.waitForIdle()
        ecran.onNodeWithText("Aider un téléphone").assertIsDisplayed()
        // L'ordinateur, en veille, ne montre plus son contenu.
        assertEquals(0f, partMagenta())
        ecran.onNodeWithTag("salle").performTouchInput { click(Offset(width * .36f, height * .068f)) }
        ecran.waitUntil(15_000) { ecran.onAllNodesWithText("Connexion").fetchSemanticsNodes().isNotEmpty() && partMagenta() > .2f }
        ecran.onNodeWithText("Aider un téléphone").assertDoesNotExist()
        ecran.onNodeWithText("Connexion").assertIsDisplayed()
    }

    @Test
    fun la_salle_passe_d_elle_meme_a_l_appareil_aide() {
        var enMain by mutableStateOf(false)
        var appareil by mutableStateOf(Appareil(null))
        ecran.setContent {
            SalleEnAttente(
                Modifier.fillMaxSize().testTag("salle"), enMain = enMain, choisir = { enMain = it }, appareil = appareil,
                telephone = { Text("Écran du téléphone") },
            ) { Text("Écran du PC") }
        }
        ecran.waitForIdle()
        assertEquals(false, enMain)
        ecran.runOnUiThread { appareil = Appareil(true) }
        ecran.waitUntil(15_000) { ecran.onAllNodesWithText("Écran du téléphone").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(true, enMain)
        // Pendant une séance, le doigt ne repose pas le smartphone.
        ecran.onNodeWithTag("salle").performTouchInput { click(Offset(width * .36f, height * .068f)) }
        ecran.waitForIdle()
        ecran.onNodeWithText("Écran du téléphone").assertIsDisplayed()
        ecran.runOnUiThread { appareil = Appareil(false) }
        ecran.waitUntil(15_000) { ecran.onAllNodesWithText("Écran du téléphone").fetchSemanticsNodes().isEmpty() && !enMain }
    }

    /** Points couleur de peau au bord de l'écran du smartphone. */
    private fun peauSurLEcran(): Int {
        val image = ecran.onNodeWithTag("salle").captureToImage().asAndroidBitmap()
        val e = Presentation(Salle(Vue(image.width.toFloat(), image.height.toFloat(), 1920, 1080, marge = 0f)), 1f).ecran
        return (e.haut.toInt() + 10 until e.bas.toInt() - 10 step 4).sumOf { y ->
            (e.gauche.toInt() + 8..e.gauche.toInt() + 40 step 4).plus(e.droite.toInt() - 40..e.droite.toInt() - 8 step 4).count { x ->
                val c = image.getPixel(x, y)
                AndroidColor.red(c) > AndroidColor.blue(c) + 30 && AndroidColor.red(c) > 90
            }
        }
    }

    @Test
    fun doigts_devant_le_contenu_du_smartphone() {
        afficherLesDeux()
        prendre()
        ecran.waitUntil(5_000) { peauSurLEcran() > 50 }
    }

    @Test
    fun retour_repose_le_smartphone() {
        afficherLesDeux()
        prendre()
        ecran.runOnUiThread { ecran.activity.onBackPressedDispatcher.onBackPressed() }
        ecran.waitUntil(15_000) { ecran.onAllNodesWithText("Connexion").fetchSemanticsNodes().isNotEmpty() && partMagenta() > .2f }
        ecran.onNodeWithText("Aider un téléphone").assertDoesNotExist()
        ecran.onNodeWithText("Connexion").assertIsDisplayed()
    }
}
