package depano.proche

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

/** [continuer] passe au code. [ouvrir] quitte Dépano C pour les Paramètres du téléphone, [telecharger] pour le navigateur. */
@Composable
fun EcranGuide(
    etape: EtapeGuide, reperes: Reperes, changer: (EtapeGuide?) -> Unit, continuer: () -> Unit, telecharger: () -> Unit, ouvrir: (PageParametres) -> Unit,
) = Page(etape) {
    BackHandler { changer(null) }
    when (etape) {
        EtapeGuide.ACTIVER, EtapeGuide.RECOMMENCER -> {
            if (etape == EtapeGuide.ACTIVER) Phrase("Laisser votre aidant toucher l'écran", 24, FontWeight.Bold)
            else {
                Phrase("Très bien. Refaites maintenant l'activation", 24, FontWeight.Bold)
                Phrase("Cette fois, le téléphone ne devrait plus refuser.", 18)
            }
            Phrase("Par sécurité, Dépano C coupe cet accès après chaque aide. Il faut donc le redonner à chaque fois.", 18)
            Phrase("Lisez d'abord les 4 gestes ci-dessous. Appuyez ensuite sur le bouton bleu, tout en bas : les Paramètres du téléphone s'ouvrent.", 18)
            Geste(1, "Cherchez la ligne « ${reperes.liste} ». Si vous ne la voyez pas, posez le doigt sur l'écran et faites-le glisser vers le haut. Appuyez sur cette ligne.") {
                Ligne(reperes.liste)
            }
            Geste(2, "Une liste s'affiche. Appuyez sur « Dépano C ».") { Ligne("Dépano C") }
            Geste(3, "En haut de la page, à droite, appuyez sur le petit interrupteur gris.") { Ligne(reperes.interrupteur, interrupteur = true) }
            Geste(4, "Le téléphone demande s'il faut accorder le contrôle total à Dépano C. C'est normal : votre aidant en a besoin pour toucher l'écran, et il ne pourra rien faire sans votre accord. Appuyez sur « Autoriser ».") {
                Question("Accorder le contrôle total de votre appareil à Dépano C ?", "Refuser", "Autoriser")
            }
            Phrase("C'est fini : Dépano C revient toute seule.", 18)
            GrandBouton("Ouvrir les Paramètres", { ouvrir(PageParametres.ACCESSIBILITE) })
        }
        EtapeGuide.BILAN -> {
            Phrase("Ce n'est pas encore activé", 24, FontWeight.Bold)
            Phrase("Que s'est-il passé dans les Paramètres ?")
            if (reperes.blocage) GrandBouton("Un message a refusé", { changer(EtapeGuide.DEBLOQUER) })
            GrandBouton("Je me suis perdu, je recommence", { changer(EtapeGuide.ACTIVER) })
        }
        EtapeGuide.DEBLOQUER -> {
            Phrase("Lever le blocage du téléphone", 24, FontWeight.Bold)
            Phrase("Ce refus est normal : le téléphone bloque d'abord les applications qui ne viennent pas du Play Store. Lisez les 3 gestes, puis appuyez sur le bouton bleu, tout en bas.", 18)
            Geste(1, "Tout en haut de l'écran, à droite, appuyez sur les trois petits points.") { Ligne(reperes.fiche, fin = "⋮") }
            Geste(2, "Un petit menu s'ouvre. Appuyez sur « ${reperes.deblocage} ». Si le téléphone demande votre code ou votre empreinte, donnez-les : cela reste entre vous et votre téléphone.") {
                Ligne(reperes.deblocage)
            }
            Geste(3, RETOUR)
            GrandBouton("Ouvrir la page de Dépano C", { ouvrir(PageParametres.FICHE) })
        }
        EtapeGuide.TERMINE -> {
            Phrase("C'est prêt !", 28, FontWeight.Bold)
            Phrase("Votre aidant pourra toucher l'écran à votre place, seulement pendant l'aide que vous aurez acceptée. Ensuite, Dépano C coupera cet accès.")
            GrandBouton("Obtenir un code", continuer)
        }
        EtapeGuide.COUPER_BLOCAGE -> {
            Phrase("Mettre à jour Dépano C", 24, FontWeight.Bold)
            Phrase("Le téléphone a une protection qui empêche cette installation. Il faut la couper quelques minutes. Dépano C vous aidera ensuite à la remettre.", 18)
            Phrase("Lisez les 3 gestes, puis appuyez sur le bouton bleu.", 18)
            Geste(1, "Posez le doigt sur l'écran et faites-le glisser vers le haut, jusqu'à voir « Bloqueur automatique ». Appuyez dessus.") { Ligne("Bloqueur automatique") }
            Geste(2, "En haut de la page, si l'interrupteur est en couleur, appuyez dessus : il devient gris. Si le téléphone demande de confirmer, acceptez. S'il est déjà gris, ne touchez à rien.") { Ligne("Désactivé", interrupteur = true) }
            Geste(3, RETOUR)
            GrandBouton("Ouvrir la page Sécurité", { ouvrir(PageParametres.SECURITE) })
            BoutonSecondaire("C'est fait", { changer(EtapeGuide.INSTALLER) }, Modifier.widthIn(max = 480.dp))
        }
        EtapeGuide.INSTALLER -> {
            Phrase("Télécharger et installer", 24, FontWeight.Bold)
            Phrase("Vos réglages et le mot de passe de l'aidant sont gardés. Lisez les 4 gestes, puis appuyez sur le bouton bleu, tout en bas : votre navigateur Internet s'ouvre.", 18)
            Geste(1, "Le téléchargement commence. Si le navigateur demande s'il faut télécharger ce fichier quand même, acceptez.")
            Geste(2, "Attendez la fin, puis appuyez sur « Ouvrir ». Si vous ne voyez pas ce mot, posez le doigt tout en haut de l'écran, faites-le glisser vers le bas, puis appuyez sur « Depano-C.apk ».") { Ligne("Depano-C.apk", fin = "Ouvrir") }
            Geste(3, "Le téléphone peut dire que les applis inconnues ne sont pas autorisées. Dans ce cas, appuyez sur « Paramètres », puis sur l'interrupteur gris. Appuyez ensuite une fois sur la flèche « Retour ».") {
                Question("Pour votre sécurité, l'installation d'applis inconnues n'est pas autorisée.", "Annuler", "Paramètres")
                Ligne(reperes.source, interrupteur = true)
            }
            Geste(4, "Le téléphone demande s'il faut mettre à jour. Appuyez sur « Mettre à jour ». Dépano C se ferme : c'est normal. À la fin, appuyez sur « Ouvrir ».") {
                Question("Voulez-vous mettre à jour cette appli ?", "Annuler", "Mettre à jour")
            }
            GrandBouton("Télécharger", telecharger)
        }
        EtapeGuide.A_JOUR -> {
            Phrase("Dépano C est à jour", 28, FontWeight.Bold)
            Phrase("Il reste à remettre les protections du téléphone coupées pour l'installation. Dépano C vous montre chaque geste.")
            GrandBouton("Remettre ces protections", { changer(EtapeGuide.REMETTRE_SOURCES) })
        }
        EtapeGuide.REMETTRE_SOURCES -> {
            Phrase("Votre aidant ne peut plus toucher l'écran", 24, FontWeight.Bold)
            Phrase("Dépano C a coupé l'accès elle-même. Il reste à interdire de nouveau l'installation d'applications inconnues. Lisez les 3 gestes, puis appuyez sur le bouton bleu.", 18)
            if (reperes.sourceDansUnePage) {
                Geste(1, "Une liste d'applications s'affiche. Cherchez celle qui a servi à télécharger Dépano C, par exemple votre navigateur Internet. Sous son nom est écrit « Autorisée ». Appuyez dessus.") { Ligne("Navigateur") }
                Geste(2, "Appuyez sur l'interrupteur en couleur : il devient gris.") { Ligne(reperes.source, interrupteur = true, allume = true) }
            } else {
                Geste(1, "Une liste d'applications s'affiche. Cherchez une ligne dont l'interrupteur est en couleur, par exemple votre navigateur Internet.") { Ligne("Navigateur", interrupteur = true, allume = true) }
                Geste(2, "Appuyez sur cet interrupteur : il devient gris.") { Ligne("Navigateur", interrupteur = true) }
            }
            Geste(3, RETOUR)
            GrandBouton("Ouvrir cette liste", { ouvrir(PageParametres.SOURCES) })
            BoutonSecondaire("C'est fait", { changer(etape.apresRemise(reperes)) }, Modifier.widthIn(max = 480.dp))
        }
        EtapeGuide.REMETTRE_BLOCAGE -> {
            Phrase("Réactiver le Bloqueur automatique", 24, FontWeight.Bold)
            Phrase("Cette protection du téléphone a été coupée pour installer Dépano C. Lisez les 3 gestes, puis appuyez sur le bouton bleu.", 18)
            Geste(1, "Posez le doigt sur l'écran et faites-le glisser vers le haut, jusqu'à voir « Bloqueur automatique ». Appuyez dessus.") { Ligne("Bloqueur automatique") }
            Geste(2, "En haut de la page, si l'interrupteur est gris, appuyez dessus. S'il est déjà en couleur, ne touchez à rien.") { Ligne("Activé", interrupteur = true, allume = true) }
            Geste(3, RETOUR)
            GrandBouton("Ouvrir la page Sécurité", { ouvrir(PageParametres.SECURITE) })
            BoutonSecondaire("C'est fait", { changer(etape.apresRemise(reperes)) }, Modifier.widthIn(max = 480.dp))
        }
        EtapeGuide.REMIS -> {
            Phrase("Le téléphone est de nouveau protégé", 28, FontWeight.Bold)
            Phrase("Vous pouvez garder Dépano C pour la prochaine fois. Elle fonctionne avec ces protections.")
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

private const val RETOUR = "Revenez ici : appuyez sur la flèche « Retour », tout en bas de l'écran, ou faites glisser le doigt depuis le bord gauche. Recommencez jusqu'à revoir Dépano C."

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
