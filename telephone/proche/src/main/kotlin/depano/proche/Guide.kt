package depano.proche

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Réglages du téléphone avant une aide, mise à jour de Dépano C, remise des protections. Les gestes sont dans le guide à imprimer. */
enum class EtapeGuide {
    ACTIVER, BILAN, DEBLOQUER, RECOMMENCER, TERMINE,
    COUPER_PLAY_PROTECT, METTRE_A_JOUR, REMETTRE, REMIS;

    /** Étape à montrer quand le proche revient des Paramètres. */
    fun auRetour(active: Boolean) = when {
        horsAide -> this
        active -> TERMINE
        this == ACTIVER || this == RECOMMENCER -> BILAN
        this == DEBLOQUER -> RECOMMENCER
        else -> this
    }

    /** Mise à jour et protections. */
    private val horsAide get() = this >= COUPER_PLAY_PROTECT

    /** Rang parmi [ETAPES], ou null hors de la préparation d'une aide. */
    val avancement get() = if (horsAide) null else 1
}

/** Noms des réglages, les mêmes dans le guide à imprimer. */
object Noms {
    const val CONTROLE = "Activation du contrôle à distance"
    const val RESTREINTS = "Activation des paramètres restreints"
    const val MISE_A_JOUR = "Téléchargement de la mise à jour"
    const val COUPER_PLAY_PROTECT = "Désactivation de Play Protect"
    const val COUPER_BLOQUEUR = "Désactivation du Bloqueur automatique"
    const val PROTECTIONS = "Réactivation des protections"
    const val PLAY_PROTECT = "Réactivation de Play Protect"
    const val BLOQUEUR = "Réactivation du Bloqueur automatique"
    const val SOURCES = "Blocage des applis inconnues"
}

/** Page des Paramètres du téléphone. */
enum class PageParametres { ACCESSIBILITE, FICHE, APPLICATIONS, SOURCES, BLOQUEUR, PLAY_PROTECT }

/** [continuer] passe au code. [ouvrir] quitte Dépano C pour les Paramètres du téléphone, [telecharger] pour le navigateur. */
@Composable
fun EcranGuide(
    etape: EtapeGuide, reperes: Reperes, changer: (EtapeGuide?) -> Unit, continuer: () -> Unit, telecharger: () -> Unit, ouvrir: (PageParametres) -> Unit,
) = Page(etape, bandeau = { etape.avancement?.let { Avancement(ETAPES, it) } }) {
    BackHandler { changer(null) }
    when (etape) {
        EtapeGuide.ACTIVER, EtapeGuide.RECOMMENCER -> {
            Phrase(if (etape == EtapeGuide.ACTIVER) "Laisser votre aidant toucher l'écran" else "Encore une fois, pour finir", 26, FontWeight.Bold)
            GrandBouton(Noms.CONTROLE, { ouvrir(PageParametres.ACCESSIBILITE) })
        }
        EtapeGuide.BILAN -> {
            Phrase("Ce n'est pas encore activé", 26, FontWeight.Bold)
            if (reperes.blocage) {
                Phrase("« Dépano C » était en gris ?")
                GrandBouton("Oui, c'était gris", { changer(EtapeGuide.DEBLOQUER) })
                Secondaire("Non, je recommence") { changer(EtapeGuide.ACTIVER) }
            } else GrandBouton("Recommencer", { changer(EtapeGuide.ACTIVER) })
        }
        EtapeGuide.DEBLOQUER -> {
            Phrase("Débloquer Dépano C", 26, FontWeight.Bold)
            GrandBouton(Noms.RESTREINTS, { ouvrir(reperes.pageDeblocage) })
        }
        EtapeGuide.TERMINE -> {
            Phrase("C'est prêt !", 30, FontWeight.Bold)
            GrandBouton("Obtenir un code", continuer)
        }
        EtapeGuide.COUPER_PLAY_PROTECT -> {
            Phrase("Avant la mise à jour", 26, FontWeight.Bold)
            GrandBouton(Noms.COUPER_PLAY_PROTECT, { ouvrir(PageParametres.PLAY_PROTECT) })
            Secondaire("C'est fait") { changer(EtapeGuide.METTRE_A_JOUR) }
        }
        EtapeGuide.METTRE_A_JOUR -> {
            Phrase("Mettre à jour Dépano C", 26, FontWeight.Bold)
            if (reperes.bloqueur) Secondaire(Noms.COUPER_BLOQUEUR) { ouvrir(PageParametres.BLOQUEUR) }
            GrandBouton(Noms.MISE_A_JOUR, telecharger)
        }
        EtapeGuide.REMETTRE -> {
            Phrase("Protéger de nouveau le téléphone", 26, FontWeight.Bold)
            Secondaire(Noms.PLAY_PROTECT) { ouvrir(PageParametres.PLAY_PROTECT) }
            if (reperes.bloqueur) Secondaire(Noms.BLOQUEUR) { ouvrir(PageParametres.BLOQUEUR) }
            Secondaire(Noms.SOURCES) { ouvrir(PageParametres.SOURCES) }
            GrandBouton("Tout est remis", { changer(EtapeGuide.REMIS) })
        }
        EtapeGuide.REMIS -> {
            Phrase("Le téléphone est de nouveau protégé", 30, FontWeight.Bold)
            GrandBouton("Terminer", { changer(null) })
        }
    }
    when (etape) {
        EtapeGuide.COUPER_PLAY_PROTECT, EtapeGuide.METTRE_A_JOUR, EtapeGuide.REMETTRE -> TextButton({ changer(null) }) { Text("Plus tard", fontSize = 18.sp) }
        else -> Unit
    }
}

@Composable
private fun Secondaire(texte: String, action: () -> Unit) = BoutonSecondaire(texte, action, Modifier.widthIn(max = 480.dp).heightIn(min = 64.dp), 20)
