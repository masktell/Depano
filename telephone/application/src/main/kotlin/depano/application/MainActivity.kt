package depano.application

import android.os.Bundle
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import depano.commun.ThemeDepano

class MainActivity : ComponentActivity() {
    private val modele: SeanceViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(AndroidColor.TRANSPARENT), SystemBarStyle.dark(AndroidColor.TRANSPARENT))
        setContent {
            ThemeDepano {
                Surface {
                    val seance = modele.seance
                    // Seulement à l'ouverture, pas après une séance.
                    var ouverture by rememberSaveable { mutableStateOf(true) }
                    LaunchedEffect(seance) { if (seance != null) ouverture = false }
                    if (seance != null) EcranSeance(seance, modele.telephone) { modele.telephone = it }
                    else Accueil(
                        modele.serveur, modele.enCours, modele.message, modele.installation, modele.messageServeur,
                        modele::connecter, modele::changerServeur, modele::installerServeur, ouverture, modele.miseAJour,
                        modele.telephone, { modele.telephone = it },
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        modele.montrer()
    }

    override fun onStop() {
        super.onStop()
        modele.masquer()
    }
}
