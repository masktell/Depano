package depano.application

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import depano.gestes.Gestes
import depano.gestes.Vue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.json.JSONObject

class MenuPlusTest {
    @get:Rule
    val ecran = createComposeRule()
    private val envoyes = mutableListOf<String>()
    private val gestes = Gestes(Vue(800f, 600f, 800, 600), 10f, 40f) { envoyes += it }

    @Test
    fun bouton_ecran() {
        var affiche by mutableStateOf(EcranPc(1920, 1200))
        val choisis = mutableListOf<Int>()
        ecran.setContent { BoutonEcran(affiche) { choisis += it } }
        ecran.onNodeWithText("Écran", substring = true).assertDoesNotExist()
        affiche = EcranPc(1920, 1200, 1, 2)
        ecran.onNodeWithText("Écran 1/2").performClick()
        affiche = EcranPc(1920, 1200, 2, 2)
        ecran.onNodeWithText("Écran 2/2").performClick()
        assertEquals(listOf(2, 1), choisis)
    }

    @Test
    fun touches_sans_ctrl_alt_suppr() {
        ecran.setContent { BarreTouches(gestes, emptySet()) {} }
        ecran.onNodeWithText("Ctrl").assertExists()
        ecran.onNodeWithText("Ctrl+Alt+Suppr").assertDoesNotExist()
    }

    @Test
    fun passer_en_administrateur() {
        var droits by mutableStateOf(Droits.NORMAL)
        ecran.setContent { MenuPlus(droits, gestes::elever, {}) {} }
        for (possible in listOf(Droits.NORMAL, Droits.REFUSE, Droits.ECHEC)) {
            droits = possible
            ecran.onNodeWithText("Plus").performClick()
            ecran.onNodeWithText("Passer en administrateur").performClick()
        }
        assertEquals(List(3) { """{"t":"elever"}""" }, envoyes)
        for (impossible in listOf(Droits.DEMANDE, Droits.ADMIN)) {
            droits = impossible
            ecran.onNodeWithText("Plus").performClick()
            ecran.onNodeWithText("Redémarrer le PC").assertIsDisplayed()
            ecran.onNodeWithText("Passer en administrateur").assertDoesNotExist()
            ecran.onNodeWithText("Voir les gestes").performClick()
        }
    }

    @Test
    fun messages_sur_les_droits() {
        var droits by mutableStateOf(Droits.NORMAL)
        var attente by mutableStateOf(false)
        ecran.setContent { InformationPc(droits, attente) }
        val demande = "Demandez à votre proche de cliquer sur Oui."
        val question = "L'ordinateur attend une réponse de votre proche"
        droits = Droits.DEMANDE
        ecran.onNodeWithText(demande).assertIsDisplayed()
        attente = true
        ecran.onNodeWithText(demande).assertIsDisplayed()
        ecran.onNodeWithText(question).assertDoesNotExist()
        attente = false
        for ((echec, message) in listOf(
            Droits.REFUSE to "Votre proche n'a pas accepté. La séance continue.",
            Droits.ECHEC to "Le passage en administrateur a échoué. La séance continue.",
        )) {
            droits = echec
            ecran.onNodeWithText(message).assertIsDisplayed()
            ecran.mainClock.advanceTimeBy(10_000)
            ecran.onNodeWithText(message).assertDoesNotExist()
        }
        attente = true
        ecran.onNodeWithText(question).assertIsDisplayed()
        attente = false
        ecran.onNodeWithText(question).assertDoesNotExist()
    }

    @Test
    fun messages_du_pc() {
        assertEquals(Droits.ECHEC, lireDroits(JSONObject("""{"t":"droits","e":"echec"}""")))
        assertEquals(null, lireDroits(JSONObject("""{"t":"droits","e":"autre"}""")))
    }

    @Test
    fun redemarrer_confirme() {
        ecran.setContent { MenuPlus(Droits.NORMAL, {}, gestes::redemarrer) {} }
        for (reponse in listOf("Annuler", "Redémarrer")) {
            assertTrue(envoyes.isEmpty())
            ecran.onNodeWithText("Plus").performClick()
            ecran.onNodeWithText("Redémarrer le PC").performClick()
            ecran.onNodeWithText("Redémarrer le PC ?").assertIsDisplayed()
            ecran.onNodeWithText("Il faudra rouvrir Dépano et un nouveau code.").assertIsDisplayed()
            assertTrue(envoyes.isEmpty())
            ecran.onNodeWithText(reponse).performClick()
            ecran.onNodeWithText("Redémarrer le PC ?").assertDoesNotExist()
        }
        assertEquals(listOf("""{"t":"redemarrer"}"""), envoyes)
    }

    @Test
    fun legende_ouverte_pendant_une_seance() {
        var legende by mutableStateOf(false)
        ecran.setContent {
            val vibration = LocalHapticFeedback.current
            Box(Modifier.fillMaxSize().pointerInput(Unit) { suivreGestes(gestes, vibration) {} }) {
                MenuPlus(Droits.NORMAL, {}, {}) { legende = true }
                if (legende) LegendeGestes { legende = false }
            }
        }
        ecran.onNodeWithText("Plus").performClick()
        ecran.onNodeWithText("Voir les gestes").performClick()
        for ((geste, effet) in listOf(
            "Toucher" to "Clic", "Toucher deux fois" to "Double-clic", "Appui long" to "Clic droit",
            "Appui long, puis glisser" to "Déplacer un élément", "Glisser deux doigts" to "Faire défiler",
            "Écarter deux doigts" to "Zoomer", "Glisser un doigt" to "Se déplacer dans l'image zoomée",
            "Glisser un doigt autour de l'écran" to "Regarder la salle",
        )) {
            ecran.onNodeWithText(geste).performScrollTo().assertIsDisplayed().performTouchInput { click() }
            ecran.onNodeWithText(effet).assertExists()
        }
        ecran.onNodeWithText("Fermer").performClick()
        ecran.onNodeWithText("Toucher").assertDoesNotExist()
        assertTrue(envoyes.isEmpty())
    }
}
