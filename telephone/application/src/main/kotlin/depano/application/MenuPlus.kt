package depano.application

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Surface
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.Modifier
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp

/** Bouton de la barre du bas, lisible sur la salle comme sur l'écran aidé. */
@Composable
internal fun BoutonBarre(icone: Int, texte: String, modifier: Modifier = Modifier, couleur: Color = FOND_BOUTON, action: () -> Unit) =
    Surface(action, modifier.heightIn(min = 56.dp), shape = RoundedCornerShape(14.dp), color = couleur, contentColor = Color.White) {
        Column(Modifier.padding(horizontal = 2.dp, vertical = 6.dp), Arrangement.spacedBy(2.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Icon(painterResource(icone), null, Modifier.size(24.dp))
            Text(texte, fontSize = 13.sp, maxLines = 1, softWrap = false)
        }
    }

private val FOND_BOUTON = Color(0xE6182740)

/** Passe à l'écran suivant du PC. Absent s'il n'en a qu'un. */
@Composable
internal fun BoutonEcran(ecran: EcranPc, modifier: Modifier = Modifier, choisir: (Int) -> Unit) {
    if (ecran.total > 1) BoutonBarre(R.drawable.ecran, "Écran ${ecran.numero}/${ecran.total}", modifier) { choisir(ecran.numero % ecran.total + 1) }
}

@Composable
internal fun MenuPlus(droits: Droits, elever: () -> Unit, redemarrer: () -> Unit, modifier: Modifier = Modifier, voirGestes: () -> Unit) {
    var ouvert by remember { mutableStateOf(false) }
    var confirmation by remember { mutableStateOf(false) }
    Box(modifier) {
        BoutonBarre(R.drawable.plus, "Plus", Modifier.fillMaxWidth()) { ouvert = true }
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
