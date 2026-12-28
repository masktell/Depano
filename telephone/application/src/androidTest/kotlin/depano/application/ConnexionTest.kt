package depano.application

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import depano.commun.ThemeDepano
import depano.verification.Resultat
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ConnexionTest {
    @get:Rule
    val ecran = createComposeRule()
    private val essais = mutableListOf<Pair<String, String>>()
    private var reglages = 0

    private fun afficher(enCours: Boolean = false, message: String? = null) =
        ecran.setContent { FormulaireConnexion(enCours, message, { reglages++ }) { code, motDePasse -> essais += code to motDePasse } }

    @Test
    fun code_et_mot_de_passe_transmis() {
        afficher()
        ecran.onNodeWithText("Se connecter").assertIsNotEnabled()
        ecran.onNodeWithText("Code du PC").performTextInput("482 9157")
        ecran.onNodeWithText("Mot de passe").performTextInput("Clé d'été")
        ecran.onNodeWithText("Se connecter").assertIsEnabled().performClick()
        assertEquals(listOf("482915" to "Clé d'été"), essais)
        // Le code reste pour un nouvel essai, le mot de passe est effacé.
        ecran.onNodeWithText("482915").assertExists()
        ecran.onNodeWithText("Se connecter").assertIsNotEnabled()
    }

    /** Texte tel qu'il apparaît dans le champ du mot de passe. */
    private fun dessine(): String {
        val lignes = mutableListOf<TextLayoutResult>()
        ecran.onNodeWithText("Mot de passe").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(lignes) }
        return lignes.single().layoutInput.text.text
    }

    @Test
    fun caracteres_affiches_a_la_demande() {
        afficher()
        ecran.onNodeWithText("Voir les gestes").assertDoesNotExist()
        ecran.onNodeWithText("Mot de passe").performTextInput("Clé d'été")
        ecran.onNodeWithContentDescription("Voir les caractères").performClick()
        assertEquals("Clé d'été", dessine())
        ecran.onNodeWithContentDescription("Cacher les caractères").performClick()
        assertEquals("•".repeat(9), dessine())
    }

    @Test
    fun verification_en_cours() {
        afficher(enCours = true, message = "Un message")
        ecran.onNodeWithText("Vérification…").assertIsNotEnabled()
        ecran.onNodeWithText("Un message").assertExists()
    }

    @Test
    fun reglage_du_serveur() {
        afficher()
        ecran.onNodeWithText("Mon serveur").performScrollTo().performClick()
        assertEquals(1, reglages)
    }

    @Test
    fun adresse_du_serveur() {
        val adresses = mutableListOf<String>()
        ecran.setContent { FormulaireServeur("", { adresses += it }, {}, null) }
        ecran.onNodeWithText("Enregistrer").assertIsNotEnabled()
        ecran.onNodeWithText("Retour").assertDoesNotExist()
        ecran.onNodeWithText("Adresse du serveur de signalisation").performTextInput("https://depano.dupont.workers.dev/")
        ecran.onNodeWithText("Enregistrer").performClick()
        assertEquals(listOf("https://depano.dupont.workers.dev"), adresses)
    }

    @Test
    fun creation_du_serveur() {
        val jetons = mutableListOf<String>()
        ecran.setContent { EcranCreation(false, "Un message", { jetons += it }) {} }
        ecran.onNodeWithText("Un message").assertExists()
        ecran.onNodeWithText("Installer mon serveur").assertIsNotEnabled()
        ecran.onNodeWithText("Autorisation Cloudflare").performScrollTo().performTextInput("abc")
        ecran.onNodeWithText("Installer mon serveur").performScrollTo().performClick()
        assertEquals(listOf("abc"), jetons)
        ecran.onNodeWithText("Installer mon serveur").assertIsNotEnabled()
    }

    @Test
    fun accueil_dans_la_salle() {
        var serveur by mutableStateOf("")
        ecran.setContent { ThemeDepano { Accueil(serveur, false, null, false, null, { _, _ -> }, { serveur = it }, {}) } }
        // Sans serveur, l'écran du PC demande d'abord son adresse.
        ecran.onNodeWithText("Adresse du serveur de signalisation").performTextInput("https://depano.test")
        ecran.onNodeWithText("Retour").assertDoesNotExist()
        ecran.onNodeWithText("Enregistrer").assertIsDisplayed().performClick()
        for (nom in listOf("Code du PC", "Mot de passe", "Se connecter")) ecran.onNodeWithText(nom).assertIsDisplayed()
        ecran.onNodeWithText("Mon serveur").assertIsDisplayed().performClick()
        ecran.onNodeWithText("https://depano.test").assertIsDisplayed()
        ecran.onNodeWithText("Créer un serveur").assertIsDisplayed().performClick()
        ecran.onNodeWithText("Ouvrir Cloudflare").performScrollTo().assertIsDisplayed()
        ecran.onNodeWithText("Retour").performScrollTo().performClick()
        ecran.onNodeWithText("Se connecter").assertIsDisplayed()
    }

    @Test
    fun messages() {
        val perime = "Ce code n'est plus valable. Demandez un nouveau code."
        assertEquals("Mot de passe erroné. Encore 2 essais.", messagePour(Resultat.MotDePasseErrone(2)))
        assertEquals("Mot de passe erroné. Encore 1 essai.", messagePour(Resultat.MotDePasseErrone(1)))
        assertEquals(perime, messagePour(Resultat.MotDePasseErrone(0)))
        assertEquals(perime, messagePour(Resultat.CodeInconnu))
        assertEquals("Un autre téléphone utilise ce code.", messagePour(Resultat.Occupe))
        assertEquals("Trop d'essais. Attendez une minute.", messagePour(Resultat.TropDeDemandes))
        assertEquals("Connexion impossible. Vérifiez votre réseau.", messagePour(Resultat.Injoignable))
        assertEquals("Cet appareil n'a pas pu être vérifié. N'allez pas plus loin.", messagePour(Resultat.PcNonReconnu))
    }
}
