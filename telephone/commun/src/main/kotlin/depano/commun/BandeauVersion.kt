package depano.commun

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val ORANGE = Color(0xFFFF9A3D)
private val SUR_ORANGE = Color(0xFF241200)

/** Propose la version plus récente publiée sur GitHub. */
@Composable
fun BandeauVersion(numero: String, modifier: Modifier = Modifier, telecharger: () -> Unit) = Row(
    modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp).fillMaxWidth()
        .background(ORANGE, RoundedCornerShape(16.dp)).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
    Arrangement.spacedBy(8.dp),
    Alignment.CenterVertically,
) {
    Text("Nouvelle version $numero disponible", Modifier.weight(1f), SUR_ORANGE, style = MaterialTheme.typography.titleMedium)
    Button(telecharger, colors = ButtonDefaults.buttonColors(SUR_ORANGE, ORANGE)) { Text("Télécharger") }
}
