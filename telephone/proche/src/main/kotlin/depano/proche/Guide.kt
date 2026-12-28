package depano.proche

import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.heightIn
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Préparation du téléphone avant une aide, pour que l'aidant puisse toucher l'écran ; mise à jour de Dépano C ; remise des protections. */
enum class EtapeGuide {
    ACTIVER, BILAN, DEBLOQUER, RECOMMENCER, TERMINE,
    COUPER_BLOCAGE, INSTALLER, A_JOUR,
    REMETTRE_SOURCES, REMETTRE_BLOCAGE, REMIS;

    /** Étape à montrer quand le proche revient des Paramètres. */
    fun auRetour(active: Boolean) = when {
        this == COUPER_BLOCAGE || this == INSTALLER || this == A_JOUR -> this
        active -> TERMINE
        this == ACTIVER || this == RECOMMENCER -> BILAN
        this == DEBLOQUER -> RECOMMENCER
        else -> this
    }

    /** Étape suivante de la remise en état. */
    fun apresRemise(reperes: Reperes) = if (this == REMETTRE_SOURCES && reperes.bloqueur) REMETTRE_BLOCAGE else REMIS
}

/** Le Bloqueur automatique refuserait l'installation. */
fun debutMiseAJour(reperes: Reperes) = if (reperes.bloqueur) EtapeGuide.COUPER_BLOCAGE else EtapeGuide.INSTALLER

/** Étapes montrées en haut de la page, et rang de celle en cours. Null quand tout est fini. */
fun EtapeGuide.avancement(reperes: Reperes): Pair<List<String>, Int>? {
    val noms = listOfNotNull("Débloquer".takeIf { reperes.bloqueur }, "Installer", "Protéger")
    return when (this) {
        EtapeGuide.ACTIVER, EtapeGuide.BILAN, EtapeGuide.DEBLOQUER, EtapeGuide.RECOMMENCER, EtapeGuide.TERMINE -> ETAPES to 1
        EtapeGuide.COUPER_BLOCAGE -> noms to 0
        EtapeGuide.INSTALLER -> noms to noms.lastIndex - 1
        EtapeGuide.A_JOUR, EtapeGuide.REMETTRE_SOURCES, EtapeGuide.REMETTRE_BLOCAGE -> noms to noms.lastIndex
        EtapeGuide.REMIS -> null
    }
}

/** [continuer] passe au code. [ouvrir] quitte Dépano C pour les Paramètres du téléphone, [telecharger] pour le navigateur. */
@Composable
fun EcranGuide(
    etape: EtapeGuide, reperes: Reperes, changer: (EtapeGuide?) -> Unit, continuer: () -> Unit, telecharger: () -> Unit, ouvrir: (PageParametres) -> Unit,
) = Page(etape, bandeau = { etape.avancement(reperes)?.let { (noms, actuelle) -> Avancement(noms, actuelle) } }) {
    BackHandler { changer(null) }
    val contexte = LocalContext.current
    val voix = remember { Voix(contexte) }
    DisposableEffect(voix) { onDispose(voix::fermer) }
    DisposableEffect(etape) { onDispose(voix::oublier) }
    LifecycleResumeEffect(voix) {
        voix.taire()
        onPauseOrDispose {}
    }
    val partir = { page: PageParametres ->
        voix.accompagner()
        ouvrir(page)
    }
    when (etape) {
        EtapeGuide.ACTIVER, EtapeGuide.RECOMMENCER -> {
            if (etape == EtapeGuide.ACTIVER) {
                Phrase("Laisser votre aidant toucher l'écran", 26, FontWeight.Bold)
                Phrase("À refaire à chaque aide : Dépano C coupe cet accès à la fin, par sécurité.", 18)
            } else Phrase("Très bien. Refaites maintenant l'activation", 26, FontWeight.Bold)
            Gestes(
                voix,
                *if (reperes.listeAOuvrir) arrayOf(
                    GesteAFaire("Descendez jusqu'à « ${reperes.liste} » et appuyez dessus.") { Ligne(reperes.liste) },
                    GesteAFaire("Appuyez sur « Dépano C ».") { Ligne("Dépano C") },
                ) else arrayOf(GesteAFaire("Sous le titre « ${reperes.liste} », appuyez sur « Dépano C ».") { Ligne("Dépano C") }),
                GesteAFaire("Appuyez sur l'interrupteur gris, en haut à droite.") { Ligne(reperes.interrupteur, interrupteur = true) },
                GesteAFaire("Le téléphone demande s'il faut accorder le contrôle total. C'est normal. Appuyez sur « Autoriser ».") {
                    Question("Accorder le contrôle total de votre appareil à Dépano C ?", "Refuser", "Autoriser")
                },
            )
            Phrase("Dépano C revient ensuite toute seule.", 18)
            GrandBouton("Ouvrir les Paramètres", { partir(PageParametres.ACCESSIBILITE) })
        }
        EtapeGuide.BILAN -> {
            Phrase("Ce n'est pas encore activé", 26, FontWeight.Bold)
            if (reperes.blocage) {
                Phrase("« Dépano C » était en gris, comme ici ?")
                CaptureGrisee()
                GrandBouton("Oui, c'était gris", { changer(EtapeGuide.DEBLOQUER) })
                BoutonSecondaire("Non, je recommence", { changer(EtapeGuide.ACTIVER) }, Modifier.widthIn(max = 480.dp).heightIn(min = 64.dp), 20)
            } else GrandBouton("Recommencer", { changer(EtapeGuide.ACTIVER) })
        }
        EtapeGuide.DEBLOQUER -> {
            Phrase("Débloquer Dépano C", 26, FontWeight.Bold)
            Phrase("Le téléphone bloque d'abord les applications qui ne viennent pas du Play Store. C'est normal.", 18)
            Gestes(
                voix,
                GesteAFaire("Appuyez sur les trois petits points, tout en haut à droite.") { Ligne(reperes.fiche, fin = "⋮") },
                GesteAFaire("Appuyez sur « ${reperes.deblocage} ». Si le téléphone demande votre code ou votre empreinte, donnez-les : cela reste sur votre téléphone.") {
                    Ligne(reperes.deblocage)
                },
                GesteAFaire(RETOUR),
            )
            GrandBouton("Ouvrir la page de Dépano C", { partir(PageParametres.FICHE) })
        }
        EtapeGuide.TERMINE -> {
            Phrase("C'est prêt !", 30, FontWeight.Bold)
            Phrase("Votre aidant pourra toucher l'écran, seulement pendant l'aide que vous aurez acceptée.")
            GrandBouton("Obtenir un code", continuer)
        }
        EtapeGuide.COUPER_BLOCAGE -> {
            Phrase("Mettre à jour Dépano C", 26, FontWeight.Bold)
            Phrase("Une protection du téléphone empêche l'installation. Coupez-la quelques minutes : vous la remettrez ensuite.", 18)
            Gestes(
                voix,
                GesteAFaire("Descendez jusqu'à « Bloqueur automatique » et appuyez dessus.") { Ligne("Bloqueur automatique") },
                GesteAFaire("Si l'interrupteur est en couleur, appuyez dessus : il devient gris. S'il faut confirmer, acceptez.") { Ligne("Désactivé", interrupteur = true) },
                GesteAFaire(RETOUR),
            )
            GrandBouton("Ouvrir la page Sécurité", { partir(PageParametres.SECURITE) })
            BoutonSecondaire("C'est fait", { changer(EtapeGuide.INSTALLER) }, Modifier.widthIn(max = 480.dp))
        }
        EtapeGuide.INSTALLER -> {
            Phrase("Télécharger et installer", 26, FontWeight.Bold)
            Phrase("Vos réglages et le mot de passe de l'aidant sont gardés.", 18)
            Gestes(
                voix,
                GesteAFaire("Le téléchargement commence dans votre navigateur Internet. S'il pose une question, acceptez."),
                GesteAFaire("À la fin, appuyez sur « Ouvrir ». Si vous ne le voyez pas, faites glisser le doigt depuis le haut de l'écran, puis appuyez sur « Depano-C.apk ».") { Ligne("Depano-C.apk", fin = "Ouvrir") },
                GesteAFaire("Si le téléphone refuse les applis inconnues, appuyez sur « Paramètres », puis sur l'interrupteur gris, puis une fois sur « Retour ».") {
                    Question("Pour votre sécurité, l'installation d'applis inconnues n'est pas autorisée.", "Annuler", "Paramètres")
                    Ligne(reperes.source, interrupteur = true)
                },
                GesteAFaire("Appuyez sur « Mettre à jour ». Dépano C se ferme : c'est normal. À la fin, appuyez sur « Ouvrir ».") {
                    Question("Voulez-vous mettre à jour cette appli ?", "Annuler", "Mettre à jour")
                },
            )
            GrandBouton("Télécharger", {
                voix.accompagner()
                telecharger()
            })
        }
        EtapeGuide.A_JOUR -> {
            Phrase("Dépano C est à jour", 30, FontWeight.Bold)
            Phrase("Il reste à remettre les protections coupées pour l'installation.")
            GrandBouton("Remettre ces protections", { changer(EtapeGuide.REMETTRE_SOURCES) })
        }
        EtapeGuide.REMETTRE_SOURCES -> {
            Phrase("Interdire de nouveau les applications inconnues", 26, FontWeight.Bold)
            Phrase("Votre aidant ne peut déjà plus toucher l'écran.", 18)
            if (reperes.sourceDansUnePage) Gestes(
                voix,
                GesteAFaire("Appuyez sur l'application marquée « Autorisée ». C'est sans doute votre navigateur Internet.") { Ligne("Navigateur") },
                GesteAFaire("Appuyez sur l'interrupteur en couleur : il devient gris.") { Ligne(reperes.source, interrupteur = true, allume = true) },
                GesteAFaire(RETOUR),
            ) else Gestes(
                voix,
                GesteAFaire("Cherchez la ligne dont l'interrupteur est en couleur. C'est sans doute votre navigateur Internet.") { Ligne("Navigateur", interrupteur = true, allume = true) },
                GesteAFaire("Appuyez sur cet interrupteur : il devient gris.") { Ligne("Navigateur", interrupteur = true) },
                GesteAFaire(RETOUR),
            )
            GrandBouton("Ouvrir cette liste", { partir(PageParametres.SOURCES) })
            BoutonSecondaire("C'est fait", { changer(etape.apresRemise(reperes)) }, Modifier.widthIn(max = 480.dp))
        }
        EtapeGuide.REMETTRE_BLOCAGE -> {
            Phrase("Réactiver le Bloqueur automatique", 26, FontWeight.Bold)
            Gestes(
                voix,
                GesteAFaire("Descendez jusqu'à « Bloqueur automatique » et appuyez dessus.") { Ligne("Bloqueur automatique") },
                GesteAFaire("Si l'interrupteur est gris, appuyez dessus : il passe en couleur.") { Ligne("Activé", interrupteur = true, allume = true) },
                GesteAFaire(RETOUR),
            )
            GrandBouton("Ouvrir la page Sécurité", { partir(PageParametres.SECURITE) })
            BoutonSecondaire("C'est fait", { changer(etape.apresRemise(reperes)) }, Modifier.widthIn(max = 480.dp))
        }
        EtapeGuide.REMIS -> {
            Phrase("Le téléphone est de nouveau protégé", 30, FontWeight.Bold)
            Phrase("Gardez Dépano C pour la prochaine fois : elle fonctionne avec ces protections.")
            GrandBouton("Terminer", { changer(null) })
        }
    }
    when (etape) {
        EtapeGuide.TERMINE, EtapeGuide.REMIS -> Unit
        EtapeGuide.COUPER_BLOCAGE, EtapeGuide.INSTALLER, EtapeGuide.A_JOUR, EtapeGuide.REMETTRE_SOURCES, EtapeGuide.REMETTRE_BLOCAGE -> TextButton({ changer(null) }) { Text("Plus tard", fontSize = 18.sp) }
        else -> TextButton(continuer) { Text("Continuer sans laisser toucher l'écran", fontSize = 18.sp, textAlign = TextAlign.Center) }
    }
}

/** Page des Paramètres du téléphone. */
enum class PageParametres { ACCESSIBILITE, FICHE, SOURCES, SECURITE }

private const val RETOUR = "Revenez ici avec la flèche « Retour », ou en glissant le doigt depuis le bord gauche. Recommencez jusqu'à revoir Dépano C."

private class GesteAFaire(val texte: String, val image: @Composable () -> Unit = {})

/** Gestes à lire ou à écouter avant de quitter Dépano C. */
@Composable
private fun Gestes(voix: Voix, vararg gestes: GesteAFaire) {
    if (!voix.absente) BoutonSecondaire("🔊  Écouter les gestes", { voix.lire(gestes.map { it.texte }) }, Modifier.widthIn(max = 480.dp).heightIn(min = 56.dp), 19)
    gestes.forEachIndexed { i, geste -> Geste(i + 1, geste.texte, geste.image) }
}

/** Ce que montre le téléphone quand Android bloque l'activation. */
@Composable
private fun CaptureGrisee() = Image(
    painterResource(R.drawable.parametre_gris), "Dans les Paramètres, la ligne Dépano C est grise et ne répond pas.",
    Modifier.widthIn(max = 480.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.FillWidth,
)

/** Un geste à faire, avec l'image de ce qu'il faut toucher. */
@Composable
private fun Geste(numero: Int, texte: String, image: @Composable () -> Unit = {}) = Row(
    Modifier.widthIn(max = 480.dp).fillMaxWidth(), Arrangement.spacedBy(14.dp),
) {
    Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.primary, CircleShape), Alignment.Center) {
        Text("$numero", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimary)
    }
    Column(Modifier.weight(1f), Arrangement.spacedBy(10.dp)) {
        Text(texte, fontSize = 18.sp, lineHeight = 25.sp)
        image()
    }
}

/** Dessin de la question d'Android, avec la bonne réponse entourée. */
@Composable
internal fun Question(titre: String, non: String, oui: String) = Column(
    Modifier.widthIn(max = 480.dp).fillMaxWidth().clearAndSetSemantics {}.background(Color(0xFFF4F4F4), RoundedCornerShape(16.dp)).padding(16.dp),
    Arrangement.spacedBy(12.dp),
) {
    Text(titre, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFF111111))
    Text("…", fontSize = 16.sp, color = Color(0xFF777777))
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(non, Modifier.padding(horizontal = 12.dp), fontSize = 16.sp, color = Color(0xFF777777))
        Text(
            oui, Modifier.border(3.dp, Color(0xFF1A73E8), CircleShape).padding(horizontal = 16.dp, vertical = 8.dp),
            fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFF111111),
        )
    }
}

/** Dessin d'une ligne des Paramètres. Un lecteur d'écran l'ignore : le texte du geste dit déjà tout. */
@Composable
private fun Ligne(texte: String, interrupteur: Boolean = false, allume: Boolean = false, fin: String? = null) = Row(
    Modifier.fillMaxWidth().clearAndSetSemantics {}.background(Color(0xFFF4F4F4), RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
    Arrangement.SpaceBetween, Alignment.CenterVertically,
) {
    Text(texte, Modifier.weight(1f), fontSize = 17.sp, color = Color(0xFF111111))
    if (fin != null) Text(fin, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color(0xFF111111))
    if (interrupteur) Box(Modifier.size(44.dp, 26.dp).background(Color(if (allume) 0xFF1A73E8 else 0xFFA0A0A6), CircleShape).padding(3.dp), if (allume) Alignment.CenterEnd else Alignment.CenterStart) {
        Box(Modifier.size(20.dp).background(Color.White, CircleShape))
    }
}
