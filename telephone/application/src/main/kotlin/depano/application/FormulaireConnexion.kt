package depano.application

import depano.commun.ChampSecret
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val CHIFFRES = 6

/** Tient sur l'écran du PC de la salle, environ 370 × 210 dp sur un téléphone tenu droit. Avec [telephone], occupe la largeur du smartphone tenu en main. */
@Composable
fun FormulaireConnexion(
    enCours: Boolean,
    message: String?,
    reglerServeur: () -> Unit,
    annonce: @Composable () -> Unit = {},
    telephone: Boolean = false,
    connecter: (code: String, motDePasse: String) -> Unit,
) {
    var code by rememberSaveable { mutableStateOf("") }
    // Le mot de passe n'est ni enregistré ni conservé après l'essai.
    val motDePasse = remember { TextFieldState() }
    val pret = code.length == CHIFFRES && motDePasse.text.isNotEmpty() && !enCours
    val valider = {
        if (pret) {
            connecter(code, motDePasse.text.toString())
            motDePasse.clearText()
        }
    }

    PageEcran {
        annonce()
        Text("Aider un proche", style = MaterialTheme.typography.titleLarge)
        val champs = @Composable { largeurCode: Modifier, largeurSecret: Modifier ->
            OutlinedTextField(
                code,
                { saisi -> code = saisi.filter { it in '0'..'9' }.take(CHIFFRES) },
                largeurCode,
                label = { Text(if (telephone) "Code du téléphone" else "Code du PC", maxLines = 1) },
                textStyle = MaterialTheme.typography.bodyLarge.copy(letterSpacing = 3.sp),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
            )
            ChampSecret(motDePasse, "Mot de passe", largeurSecret, ImeAction.Go, valider)
        }
        if (telephone) champs(Modifier.fillMaxWidth(), Modifier.fillMaxWidth())
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { champs(Modifier.weight(.42f), Modifier.weight(.58f)) }
        if (message != null) {
            Text(
                message,
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Boutons(telephone, { TextButton(reglerServeur) { Text("Mon serveur") } }) {
            Button(valider, it.heightIn(min = 48.dp), enabled = pret) { Text(if (enCours) "Vérification…" else "Se connecter", maxLines = 1) }
        }
    }
}
