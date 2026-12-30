package depano.application

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import depano.gestes.Gestes
import depano.gestes.Vue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BarreTest {
    @get:Rule
    val ecran = createComposeRule()

    @Test
    fun boutons_tous_visibles_sur_la_salle() {
        var arrets = 0
        val gestes = Gestes(Vue(800f, 600f, 800, 600), 10f, 40f) {}
        ecran.setContent {
            Box(Modifier.fillMaxSize()) {
                SalleEnAttente(Modifier.fillMaxSize(), boutons = HAUTEUR_BARRE) { Text("Écran du PC") }
                // Largeur d'un petit téléphone.
                Barre(Modifier.align(Alignment.BottomCenter).requiredWidth(360.dp)) {
                    val part = Modifier.weight(1f)
                    Clavier(gestes, part) {}
                    BoutonBarre(R.drawable.touches, "Touches", part) {}
                    BoutonEcran(EcranPc(1920, 1080, 1, 2), part) {}
                    MenuPlus(Droits.NORMAL, {}, {}, part) {}
                    BoutonArreter({ arrets++ }, part)
                }
            }
        }
        for (nom in listOf("Clavier", "Touches", "Écran 1/2", "Plus", "Arrêter")) ecran.onNodeWithText(nom).assertIsDisplayed()
        ecran.onNodeWithText("Arrêter").performClick()
        assertEquals(1, arrets)
    }

    @Test
    fun mode_relais_annonce_puis_efface() {
        var relais by mutableStateOf(ModeRelais.INACTIF)
        ecran.setContent { AlerteRelais(relais) }
        val alerte = ecran.onNodeWithText("Mode relais actif", substring = true)
        alerte.assertDoesNotExist()
        relais = ModeRelais.PASSAGE
        alerte.assertDoesNotExist()
        assertTrue("Mode relais en cours" in texteConnexion("Reconnexion…", relais))
        relais = ModeRelais.ACTIF
        ecran.waitForIdle()
        alerte.assertIsDisplayed()
        ecran.mainClock.advanceTimeBy(9_000)
        alerte.assertDoesNotExist()
        assertEquals("Reconnexion…", texteConnexion("Reconnexion…", ModeRelais.INACTIF))
    }

    @Test
    fun liaison_muette_quand_le_compteur_ne_bouge_plus() {
        val ecoute = Ecoute(3_500)
        assertFalse(ecoute.muette(10, 1_000))
        assertFalse(ecoute.muette(12, 4_000))
        assertFalse(ecoute.muette(12, 7_400))
        assertTrue(ecoute.muette(12, 7_500))
        assertFalse(ecoute.muette(13, 8_000))
    }

    @Test
    fun relais_reconnu_a_son_adresse() {
        assertTrue(estRelais("candidate:1 1 udp 1 127.0.0.1 40000 typ relay raddr 0.0.0.0 rport 0"))
        assertFalse(estRelais("candidate:1 1 udp 1 192.0.2.7 40000 typ host"))
    }
}
