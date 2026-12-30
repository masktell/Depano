package depano.application

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import depano.gestes.Doigt

/** Écran du téléphone aidé, à la place de celui du smartphone tenu en main. */
@Composable
internal fun ImageMobile(seance: SeanceTelephone, ecran: EcranPc, coupure: Boolean) {
    val doigt = remember { Doigt(seance::agir) }
    val tactile by seance.tactile.collectAsState()
    val relais by seance.relais.collectAsState()
    val silence by seance.silence.collectAsState()
    var imageRecue by remember { mutableStateOf(false) }
    var taille by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(coupure) { if (coupure) doigt.abandonner() }
    Box(
        Modifier.fillMaxSize().onSizeChanged { taille = it }.pointerInput(Unit) {
            awaitEachGesture {
                val premier = awaitFirstDown()
                doigt.poser(premier.position.x, premier.position.y)
                try {
                    while (true) {
                        val evenement = awaitPointerEvent()
                        val suivi = evenement.changes.firstOrNull { it.id == premier.id } ?: break
                        // Android signale un geste interrompu par un relâchement déjà consommé.
                        if (!suivi.pressed) {
                            if (!suivi.isConsumed) doigt.lever()
                            break
                        }
                        if (suivi.position != suivi.previousPosition) doigt.bouger(suivi.position.x, suivi.position.y)
                        evenement.changes.forEach { it.consume() }
                    }
                } finally {
                    doigt.abandonner()
                }
            }
        },
    ) {
        AndroidView(
            { VuePc(it, seance.egl.eglBaseContext) { imageRecue = true }.also(seance::afficher) },
            Modifier.fillMaxSize(),
            onRelease = {
                seance.masquer(it)
                it.liberer()
            },
        ) {
            if (taille != IntSize.Zero) {
                doigt.placer(taille.width.toFloat(), taille.height.toFloat(), ecran.largeur, ecran.hauteur)
                val c = doigt.cadre
                it.post { it.placer(floatArrayOf(c.gauche, c.haut, c.droite, c.haut, c.droite, c.bas, c.gauche, c.bas)) }
            }
        }
        Column(Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally) {
            if (!coupure && imageRecue && !silence) AlerteRelais(relais)
            when {
                coupure -> Bulle(texteConnexion("Reconnexion…", relais))
                !imageRecue -> Bulle("L'image arrive…")
                silence -> Bulle(TEXTE_SILENCE)
                !tactile -> Bulle("Vous voyez l'écran sans pouvoir le toucher : votre proche doit activer Dépano C dans l'accessibilité.")
            }
        }
    }
}

/** Boutons d'Android, quand le téléphone aidé se commande par gestes et n'en montre pas. */
@Composable
internal fun BoutonsMobile(seance: SeanceTelephone, modifier: Modifier = Modifier) {
    val doigt = remember { Doigt(seance::agir) }
    BoutonBarre(R.drawable.recents, "Récents", modifier) { doigt.systeme("recents") }
    BoutonBarre(R.drawable.accueil, "Accueil", modifier) { doigt.systeme("accueil") }
    BoutonBarre(R.drawable.retour, "Retour", modifier) { doigt.systeme("retour") }
}
