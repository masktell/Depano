package depano.application

import androidx.compose.ui.res.painterResource
import androidx.compose.ui.Modifier
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp

@Composable
internal fun BoutonBarre(texte: String, action: () -> Unit) =
    FilledTonalButton(action, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(texte, maxLines = 1) }

@Composable
internal fun BoutonIcone(icone: Int, nom: String, action: () -> Unit) =
    FilledTonalIconButton(action, Modifier.size(48.dp)) { Icon(painterResource(icone), nom) }

/** Passe à l'écran suivant du PC. Absent s'il n'en a qu'un. */
@Composable
internal fun BoutonEcran(ecran: EcranPc, choisir: (Int) -> Unit) {
    if (ecran.total > 1) BoutonBarre("Écran ${ecran.numero}/${ecran.total}") { choisir(ecran.numero % ecran.total + 1) }
}

@Composable
internal fun MenuPlus(droits: Droits, elever: () -> Unit, redemarrer: () -> Unit, voirGestes: () -> Unit) {
    var ouvert by remember { mutableStateOf(false) }
    var confirmation by remember { mutableStateOf(false) }
    Box {
        BoutonBarre("Plus") { ouvert = true }
        DropdownMenu(ouvert, { ouvert = false }) {
            DropdownMenuItem({ Text("Voir les gestes") }, { ouvert = false; voirGestes() })
            if (droits != Droits.DEMANDE && droits != Droits.ADMIN) {
                DropdownMenuItem({ Text("Passer en administrateur") }, { ouvert = false; elever() })
            }
            DropdownMenuItem({ Text("Redémarrer le PC") }, { ouvert = false; confirmation = true })
        }
    }
    if (confirmation) {
        AlertDialog(
            onDismissRequest = { confirmation = false },
            confirmButton = { TextButton({ confirmation = false; redemarrer() }) { Text("Redémarrer") } },
            dismissButton = { TextButton({ confirmation = false }) { Text("Annuler") } },
            title = { Text("Redémarrer le PC ?") },
            text = { Text("Il faudra rouvrir Dépano et un nouveau code.") },
        )
    }
}
