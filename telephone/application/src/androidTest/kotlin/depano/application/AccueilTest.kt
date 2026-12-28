package depano.application

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import depano.commun.ThemeDepano
import depano.verification.MiseAJour
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AccueilTest {
    @get:Rule
    val ecran = createComposeRule()

    private var connexions = 0

    private fun afficher(miseAJour: MiseAJour?) = ecran.setContent {
        var telephone by remember { mutableStateOf(false) }
        ThemeDepano {
            Accueil("https://depano.test", false, null, false, null, { _, _ -> connexions++ }, {}, {}, miseAJour = miseAJour, telephone = telephone, choisir = { telephone = it })
        }
    }

    private fun prendreLeSmartphone() {
        // Refusé tant que la salle n'est pas affichée.
        ecran.waitUntil(20_000) {
            ecran.onAllNodesWithContentDescription("Aider un téléphone").fetchSemanticsNodes().firstOrNull()?.let {
                ecran.onNodeWithContentDescription("Aider un téléphone").performSemanticsAction(SemanticsActions.OnClick)
            }
            ecran.onAllNodesWithText("Code du téléphone").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun le_smartphone_prend_le_relais_de_l_ordinateur() {
        afficher(MiseAJour("0.3.0", "https://depano.test/Depano-S.apk"))
        prendreLeSmartphone()
        ecran.onNodeWithText("Nouvelle version 0.3.0 disponible").assertIsDisplayed()
        ecran.onNodeWithText("Code du PC").assertDoesNotExist()
        ecran.onNodeWithText("Code du téléphone").performTextInput("482915")
        ecran.onNodeWithText("Mot de passe").performTextInput("Clé d'été")
        ecran.onNodeWithText("Se connecter").performScrollTo().performClick()
        assertEquals(1, connexions)
    }

    @Test
    fun les_boutons_du_smartphone_tiennent_sur_une_ligne() {
        afficher(null)
        prendreLeSmartphone()
        surUneLigne("Se connecter", "Mon serveur")
        ecran.onNodeWithText("Mon serveur").performScrollTo().performClick()
        surUneLigne("Retour", "Enregistrer", "Créer un serveur")
    }

    private fun surUneLigne(vararg boutons: String) = boutons.forEach {
        val hauteur = ecran.onNodeWithText(it).getUnclippedBoundsInRoot().run { bottom - top }
        assertTrue("$it : $hauteur", hauteur < 60.dp)
    }

    @Test
    fun serveur_reglable_depuis_le_smartphone() {
        afficher(null)
        prendreLeSmartphone()
        ecran.onNodeWithText("Mon serveur").performScrollTo().performClick()
        ecran.onNodeWithText("Adresse du serveur").assertIsDisplayed()
    }

    @Test
    fun nouvelle_version_annoncee_sur_l_ordinateur() {
        afficher(MiseAJour("0.3.0", "https://depano.test/Depano-S.apk"))
        ecran.onNodeWithText("Nouvelle version 0.3.0 disponible").assertIsDisplayed()
        ecran.onNodeWithText("Télécharger").assertIsDisplayed()
        ecran.onNodeWithText("Aider un proche").assertIsDisplayed()
    }

    @Test
    fun rien_d_annonce_sans_nouvelle_version() {
        afficher(null)
        ecran.onNodeWithText("Aider un proche").assertIsDisplayed()
        ecran.onNodeWithText("Télécharger").assertDoesNotExist()
    }
}
