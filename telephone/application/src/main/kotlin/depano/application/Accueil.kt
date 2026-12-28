package depano.application

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import depano.commun.BandeauVersion
import depano.verification.MiseAJour

/** La salle dès l'ouverture : la connexion et l'adresse du serveur se saisissent sur l'écran du PC. */
@Composable
fun Accueil(
    serveur: String,
    enCours: Boolean,
    message: String?,
    installation: Boolean,
    messageServeur: String?,
    connecter: (code: String, motDePasse: String) -> Unit,
    enregistrer: (String) -> Unit,
    installer: (String) -> Unit,
    arrivee: Boolean = false,
    miseAJour: MiseAJour? = null,
    telephone: Boolean = false,
    choisir: (telephone: Boolean) -> Unit = {},
) {
    var reglages by rememberSaveable { mutableStateOf(serveur.isEmpty()) }
    var creation by rememberSaveable { mutableStateOf(false) }
    if (creation) {
        EcranCreation(installation, messageServeur, installer) {
            creation = false
            reglages = serveur.isEmpty()
        }
        return
    }
    // Le même réglage, sur l'écran qui sert : celui de l'ordinateur ou celui du smartphone.
    val monServeur = @Composable { surTelephone: Boolean ->
        FormulaireServeur(
            serveur,
            {
                enregistrer(it)
                reglages = false
            },
            { creation = true },
            { reglages = false }.takeIf { serveur.isNotEmpty() },
            surTelephone,
        )
    }
    Box(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
        SalleEnAttente(
            Modifier.fillMaxSize(),
            arrivee,
            telephone,
            choisir,
            telephone = { if (reglages) monServeur(true) else FormulaireConnexion(enCours, message, { reglages = true }, telephone = true, connecter = connecter) },
        ) {
            if (reglages) monServeur(false) else FormulaireConnexion(enCours, message, { reglages = true }, connecter = connecter)
        }
        if (miseAJour != null) {
            val navigateur = LocalUriHandler.current
            // Le navigateur télécharge, puis Android propose l'installation. Sans navigateur, rien ne s'ouvre.
            BandeauVersion(miseAJour.numero) {
                try {
                    navigateur.openUri(miseAJour.adresse)
                } catch (_: IllegalArgumentException) {
                }
            }
        }
    }
}

/** Défile si le contenu dépasse de l'écran du PC. */
@Composable
internal fun PageEcran(contenu: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp),
    Arrangement.spacedBy(8.dp),
    Alignment.CenterHorizontally,
    contenu,
)

/** Côte à côte sur l'écran du PC. L'un sous l'autre sur le smartphone, trop étroit pour deux boutons. */
@Composable
internal fun Boutons(telephone: Boolean, secondaire: @Composable () -> Unit, principal: @Composable (Modifier) -> Unit) {
    if (telephone) {
        principal(Modifier.fillMaxWidth())
        secondaire()
    } else {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            secondaire()
            principal(Modifier)
        }
    }
}
