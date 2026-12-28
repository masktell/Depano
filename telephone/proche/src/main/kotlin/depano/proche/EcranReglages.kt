package depano.proche

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import depano.commun.ChampSecret
import depano.verification.MotDePasseAidant
import depano.verification.lireAdresse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Adresse du serveur et mot de passe, choisis par l'aidant. [termine] est appelée une fois les réglages enregistrés ou le changement abandonné. */
@Composable
fun EcranReglages(reglages: Reglages, termine: () -> Unit) {
    val changement = remember { reglages.complets }
    var serveur by rememberSaveable { mutableStateOf(reglages.serveur.orEmpty()) }
    var verifie by rememberSaveable { mutableStateOf(false) }
    // Les mots de passe ne sont pas enregistrés avec l'état de l'écran.
    val (ancien, nouveau, confirmation) = remember { List(3) { TextFieldState() } }
    var erreur by remember { mutableStateOf<String?>(null) }
    var libre by remember { mutableStateOf(true) }
    val portee = rememberCoroutineScope()

    fun enregistrer() {
        val choisi = nouveau.text.toString()
        erreur = erreurReglages(changement, serveur, choisi, confirmation.text.toString(), verifie)
        if (erreur != null) return
        libre = false
        portee.launch {
            val (accepte, garde) = withContext(Dispatchers.Default) {
                val accepte = !changement || reglages.motDePasse?.correspond(ancien.text.toString()) == true
                accepte to if (accepte && choisi.isNotEmpty()) MotDePasseAidant.creer(choisi) else null
            }
            libre = true
            if (accepte) {
                reglages.enregistrer(lireAdresse(serveur)!!, garde)
                termine()
            } else {
                erreur = "Le mot de passe actuel n'est pas le bon."
            }
        }
    }

    BackHandler(changement && libre, termine)
    Page {
        val largeur = Modifier.widthIn(max = 480.dp).fillMaxWidth()
        Phrase(if (changement) "Réglages de l'aidant" else "Première utilisation : réglages de l'aidant", 24, FontWeight.Bold)
        Alerte("ATTENTION AUX ARNAQUES") {
            Text(fort("Ce mot de passe donne *le contrôle total* de ce téléphone."), fontSize = 18.sp)
            Text("Il ne se définit que dans deux situations :", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Situation("L'aidant est à côté de vous", fort("Il remplit cette page lui-même."))
            Situation("L'aidant est au téléphone", fort("Posez-lui d'abord *plusieurs questions dont lui seul connaît les réponses*."))
        }
        OutlinedTextField(
            serveur, { serveur = it }, largeur, label = { Text("Adresse du serveur de signalisation") },
            placeholder = { Text("https://depano.exemple.fr") }, singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        )
        if (changement) ChampSecret(ancien, "Mot de passe actuel", largeur, ImeAction.Next)
        ChampSecret(nouveau, if (changement) "Nouveau mot de passe" else "Mot de passe à choisir", largeur, ImeAction.Next)
        ChampSecret(confirmation, "Le même, une seconde fois", largeur, ImeAction.Done)
        Text(if (changement) "Laissez vide pour ne pas changer le mot de passe." else "10 caractères au moins.", largeur, fontSize = 15.sp)
        Row(largeur.toggleable(verifie, role = Role.Checkbox) { verifie = it }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(verifie, null)
            Text("J'ai vérifié que l'aidant est bien à côté de moi, ou que c'est bien lui au téléphone.", fontSize = 17.sp)
        }
        erreur?.let { Text(it, largeur.semantics { liveRegion = LiveRegionMode.Assertive }, fontSize = 17.sp, color = MaterialTheme.colorScheme.error) }
        GrandBouton(if (libre) "Enregistrer" else "Un instant…", ::enregistrer, libre = libre)
        if (changement) TextButton(termine, enabled = libre) { Text("Annuler", fontSize = 17.sp) }
    }
}
