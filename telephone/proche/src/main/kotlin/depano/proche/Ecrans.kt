package depano.proche

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.semantics.clearAndSetSemantics
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import depano.commun.BandeauVersion
import depano.verification.MiseAJour
import kotlinx.coroutines.delay

/** Ce que le proche peut demander. */
class Commandes(
    val code: () -> Unit = {},
    val accepter: () -> Unit = {},
    val refuser: () -> Unit = {},
    val arreter: () -> Unit = {},
    val reglages: () -> Unit = {},
    val preparer: () -> Unit = {},
    val remettre: () -> Unit = {},
    val mettreAJour: () -> Unit = {},
)

internal val ROUGE = Color(0xFFB42318)
private val SURLIGNEUR = Color(0xFFFFD84A)

private const val LECTURE_S = 5

/** Étapes [noms], celle en cours ayant le rang [actuelle]. */
@Composable
internal fun Avancement(noms: List<String>, actuelle: Int) = Row(
    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)
        .clearAndSetSemantics { contentDescription = "Étape ${actuelle + 1} sur ${noms.size} : ${noms[actuelle].substringAfter(". ")}" },
    Arrangement.spacedBy(6.dp),
) {
    noms.forEachIndexed { i, nom ->
        val couleur = MaterialTheme.colorScheme.primary
        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().height(8.dp).background(if (i == actuelle) couleur else if (i < actuelle) couleur.copy(alpha = .5f) else Color(0xFF2B3A55), CircleShape))
            Text(nom, fontSize = 15.sp, fontWeight = if (i == actuelle) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
        }
    }
}

/** Colonne centrée, qui défile si le texte est agrandi. Elle s'ouvre en haut à chaque nouvelle [page]. [bandeau] reste au-dessus. */
@Composable
internal fun Page(page: Any? = null, bandeau: @Composable () -> Unit = {}, contenu: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().safeDrawingPadding()) {
    bandeau()
    Column(
        Modifier.weight(1f).fillMaxWidth().verticalScroll(key(page) { rememberScrollState() }).padding(24.dp),
        Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
        contenu,
    )
}

@Composable
internal fun Phrase(texte: String, taille: Int = 20, graisse: FontWeight = FontWeight.Normal) =
    Text(texte, Modifier.widthIn(max = 480.dp).fillMaxWidth(), fontSize = taille.sp, lineHeight = (taille * 1.4f).sp, fontWeight = graisse, textAlign = TextAlign.Center)

@Composable
internal fun GrandBouton(texte: String, action: () -> Unit, couleur: Color? = null, libre: Boolean = true) = Button(
    action, Modifier.widthIn(max = 480.dp).fillMaxWidth().heightIn(min = 64.dp), enabled = libre,
    colors = if (couleur == null) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColors(couleur, Color.White),
) { Text(texte, fontSize = 20.sp, textAlign = TextAlign.Center) }

/** Cadre d'alerte rouge, comme dans Dépano C sur Windows. */
@Composable
internal fun Alerte(titre: String, contenu: @Composable ColumnScope.() -> Unit) = Card(
    Modifier.widthIn(max = 480.dp).fillMaxWidth(),
    colors = CardDefaults.cardColors(Color(0xFF3A1214), Color.White), border = BorderStroke(2.dp, Color(0xFFFF6B5E)),
) {
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(10.dp)) {
        Text(titre, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFFB4AB))
        contenu()
    }
}

/** Encadré d'une alerte, sous un titre surligné. */
@Composable
internal fun Situation(titre: String, texte: AnnotatedString) = Column(
    Modifier.fillMaxWidth().background(Color(0xFF5C0E0A), RoundedCornerShape(6.dp)).padding(14.dp), Arrangement.spacedBy(4.dp),
) {
    Text(titre, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = SURLIGNEUR)
    Text(texte, fontSize = 18.sp)
}

/** Texte dont la partie entre astérisques est mise en valeur. */
internal fun fort(texte: String) = buildAnnotatedString {
    texte.split('*').forEachIndexed { i, morceau ->
        if (i % 2 == 0) append(morceau) else withStyle(SpanStyle(color = SURLIGNEUR, fontWeight = FontWeight.Bold)) { append(morceau) }
    }
}

@Composable
fun EcranPrincipal(etat: Etat, tactile: Boolean, miseAJour: MiseAJour?, protectionsRemises: Boolean, reperes: Reperes, commandes: Commandes) = Page(
    etat,
    bandeau = {
        if (miseAJour != null && etat.auRepos) BandeauVersion(miseAJour.numero, telecharger = commandes.mettreAJour)
        etat.avancement?.let { Avancement(ETAPES, it) }
    },
) {
    BackHandler(etat is Etat.Code || etat == Etat.Demande, commandes.arreter)
    when (etat) {
        Etat.Accueil -> {
            Phrase("Besoin d'aide ?", 30, FontWeight.Bold)
            Phrase("Appelez d'abord votre aidant au téléphone.")
            Phrase("Quand il vous répond, appuyez ici :")
            GrandBouton("Mon aidant est au téléphone", commandes.code)
        }
        Etat.Preparation -> Phrase("Un instant…")
        is Etat.Code -> CodeAffiche(etat, commandes.arreter)
        Etat.Demande -> Demande(reperes, commandes)
        Etat.EnCours, Etat.Reconnexion -> {
            Phrase(if (etat == Etat.Reconnexion) "Reconnexion…" else "Aide en cours", 28, FontWeight.Bold)
            Phrase(if (tactile) "Votre aidant voit ce téléphone et peut s'en servir." else "Votre aidant voit ce téléphone, mais ne peut pas le toucher.")
            GrandBouton("Arrêter", commandes.arreter, ROUGE)
        }
        is Etat.Fin -> {
            Phrase(texte(etat.motif))
            GrandBouton(bouton(etat.motif), commandes.code)
        }
    }
    if (!tactile && (etat is Etat.Code || etat.enSeance)) Preparation(commandes.preparer)
    if (!protectionsRemises && etat is Etat.Fin) RemiseEnEtat(commandes.remettre)
    if (etat == Etat.Accueil || etat is Etat.Fin) {
        if (!protectionsRemises && etat == Etat.Accueil) TextButton(commandes.remettre) { Text("Remettre les protections du téléphone", fontSize = 18.sp) }
        TextButton(commandes.reglages) { Text("Réglages de l'aidant", fontSize = 18.sp) }
    }
}

@Composable
private fun CodeAffiche(etat: Etat.Code, annuler: () -> Unit) {
    var reste by remember(etat) { mutableLongStateOf(resteSecondes(etat.limite)) }
    LaunchedEffect(etat) {
        while (reste > 0) {
            delay(1000)
            reste = resteSecondes(etat.limite)
        }
    }
    Phrase("Dictez ces chiffres à votre aidant", 26, FontWeight.Bold)
    Text(
        etat.code.chunked(3).joinToString(" "),
        // Un lecteur d'écran dit les chiffres un à un.
        Modifier.semantics { contentDescription = etat.code.toList().joinToString(" ") },
        fontSize = 60.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, maxLines = 1,
    )
    Phrase(decompte(reste), 18)
    Phrase("Puis attendez : une question s'affichera ici.")
    BoutonSecondaire("Annuler", annuler, Modifier.widthIn(max = 480.dp).heightIn(min = 64.dp), 20)
}

private fun resteSecondes(limite: Long) = ((limite - SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0)

fun decompte(reste: Long): String =
    if (reste >= 60) "Encore valable ${reste / 60} min ${"%02d".format(reste % 60)}" else "Encore valable $reste s"

@Composable
private fun Demande(reperes: Reperes, commandes: Commandes) {
    var reste by remember { mutableIntStateOf(LECTURE_S) }
    LaunchedEffect(Unit) {
        while (reste > 0) {
            delay(1000)
            reste--
        }
    }
    Phrase("Est-ce bien votre aidant au téléphone ?", 26, FontWeight.Bold)
    Alerte("Vous reconnaissez sa voix ?") {
        Text("Votre aidant va voir tout votre écran, y compris vos messages, et pouvoir s'en servir.", fontSize = 18.sp)
        Text("Un inconnu vous a appelé ?", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFFB4AB))
        Text("Banque, Microsoft, police : c'est une arnaque. Refusez et raccrochez.", fontSize = 18.sp)
    }
    GrandBouton("Non, refuser", commandes.refuser, ROUGE)
    BoutonSecondaire(boutonAccepter(reste), commandes.accepter, Modifier.widthIn(max = 480.dp).heightIn(min = 64.dp), 20, libre = reste == 0)
    Phrase("Après « Oui », le téléphone pose une dernière question. Appuyez sur le bouton de droite :", 18)
    Question(reperes.questionPartage, "Annuler", reperes.boutonPartage)
}

@Composable
internal fun BoutonSecondaire(texte: String, action: () -> Unit, modifier: Modifier = Modifier, taille: Int = 18, libre: Boolean = true) = OutlinedButton(
    action, modifier.fillMaxWidth().heightIn(min = 52.dp), libre,
    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
) { Text(texte, fontSize = taille.sp) }

@Composable
private fun Preparation(preparer: () -> Unit) = Card(
    Modifier.widthIn(max = 480.dp).fillMaxWidth(),
    colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurface),
) {
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(10.dp)) {
        Text("Votre aidant ne peut pas encore toucher l'écran", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text("Il manque un réglage. Dépano C vous montre chaque geste.", fontSize = 17.sp)
        BoutonSecondaire("Faire ce réglage", preparer)
    }
}

@Composable
private fun RemiseEnEtat(remettre: () -> Unit) = Card(
    Modifier.widthIn(max = 480.dp).fillMaxWidth(),
    colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurface),
) {
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(10.dp)) {
        Text("Protéger de nouveau le téléphone", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text("Dépano C a déjà coupé l'accès à l'écran. Il reste à remettre les protections coupées pour l'installer. C'est à faire une seule fois, et Dépano C vous montre chaque geste.", fontSize = 17.sp)
        BoutonSecondaire("Remettre ces protections", remettre)
    }
}
