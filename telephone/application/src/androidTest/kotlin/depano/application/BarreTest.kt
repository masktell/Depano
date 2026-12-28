package depano.application

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.Text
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
}
