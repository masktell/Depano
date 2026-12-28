package depano.application

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import depano.commun.ChampSecret
import depano.verification.Installation
import depano.verification.ServeurAidant
import depano.verification.lireAdresse

/** Adresse du serveur de signalisation, sur l'écran du PC de la salle ou, avec [telephone], sur le smartphone tenu en main. [fermer] est null tant qu'aucune adresse n'est connue. */
@Composable
fun FormulaireServeur(actuelle: String, enregistrer: (String) -> Unit, creer: () -> Unit, fermer: (() -> Unit)?, telephone: Boolean = false) {
    var adresse by rememberSaveable(actuelle) { mutableStateOf(actuelle) }
    val lue = lireAdresse(adresse)
    val valider = { lue?.let(enregistrer) ?: Unit }
    if (fermer != null) BackHandler(onBack = fermer)
    PageEcran {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("Mon serveur", style = MaterialTheme.typography.titleLarge)
            if (fermer != null) TextButton(fermer) { Text("Retour") }
        }
        OutlinedTextField(
            adresse, { adresse = it }, Modifier.fillMaxWidth(),
            label = { Text(if (telephone) "Adresse du serveur" else "Adresse du serveur de signalisation", maxLines = 1) },
            placeholder = { Text("https://depano.exemple.fr") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions { valider() },
        )
        Boutons(telephone, { TextButton(creer) { Text("Créer un serveur") } }) {
            Button(valider, it, enabled = lue != null) { Text("Enregistrer", maxLines = 1) }
        }
    }
}

/** Installation d'un serveur neuf, pas à pas. */
@Composable
fun EcranCreation(installation: Boolean, message: String?, installer: (String) -> Unit, fermer: () -> Unit) {
    // Le jeton donne accès au compte : ni enregistré, ni conservé après l'installation.
    val jeton = remember { TextFieldState() }
    val liens = LocalUriHandler.current
    val ouvrir = { page: String ->
        try {
            liens.openUri(page)
        } catch (_: IllegalArgumentException) {
        } catch (_: ActivityNotFoundException) {
        }
    }
    BackHandler(!installation, fermer)

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        val largeur = Modifier.widthIn(max = 420.dp).fillMaxWidth()
        val grand = largeur.heightIn(min = 56.dp)
        Text("Créer mon serveur gratuit", style = MaterialTheme.typography.headlineSmall)
        Text("Il met en relation ce téléphone et le PC à aider. Son adresse est ensuite à saisir dans Dépano C.", largeur)
        Text("1. Créez un compte gratuit chez Cloudflare, ou passez à l'étape 2 si vous en avez un.", largeur)
        OutlinedButton({ ouvrir(ServeurAidant.PAGE_COMPTE) }, grand) { Text("Ouvrir Cloudflare") }
        Text("2. Créez une autorisation : la page est déjà remplie. Descendez, continuez jusqu'à « Create Token », puis copiez le texte affiché.", largeur)
        OutlinedButton({ ouvrir(ServeurAidant.PAGE_JETON) }, grand) { Text("Créer l'autorisation") }
        Text("3. Collez-la ici. Dépano S s'en sert une fois et ne la garde pas.", largeur)
        ChampSecret(jeton, "Autorisation Cloudflare", largeur)
        Button(
            {
                installer(jeton.text.toString())
                jeton.clearText()
            },
            grand,
            enabled = jeton.text.isNotBlank() && !installation,
        ) { Text(if (installation) "Installation…" else "Installer mon serveur") }
        if (message != null) {
            Text(message, largeur.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.secondary)
        }
        TextButton(fermer, enabled = !installation) { Text("Retour") }
    }
}

fun messagePour(resultat: Installation): String = when (resultat) {
    is Installation.Faite -> "Serveur prêt : ${resultat.adresse}. Il peut mettre quelques minutes à répondre."
    Installation.JetonRefuse -> "Cloudflare a refusé cette autorisation. Créez-en une nouvelle à l'étape 2."
    Installation.Injoignable -> "Cloudflare ne répond pas. Vérifiez votre réseau."
    is Installation.Echec -> "L'installation a échoué. Cloudflare répond : ${resultat.message}"
}
