package depano.application

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.RowScope
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import depano.gestes.Gestes
import depano.gestes.Saisie
import depano.gestes.Salle
import depano.gestes.Vue
import kotlinx.coroutines.delay

private const val ATTENTE_ECRAN_MS = 3_000L
private const val DUREE_REFUS_MS = 6_000L
private const val DUREE_RELAIS_MS = 8_000L
private const val WINDOWS = 0x5B
private val MODIFICATRICES = listOf("Ctrl" to Gestes.CTRL, "Alt" to Gestes.ALT, "Maj" to Gestes.MAJ, "Windows" to WINDOWS)
private val TOUCHES = listOf(
    "Échap" to 27, "Tab" to 9, "Entrée" to Gestes.ENTREE, "Suppr" to 46, "←" to 37, "↑" to 38, "↓" to 40, "→" to 39,
) + (1..12).map { "F$it" to 111 + it }

@Composable
fun EcranSeance(seance: SeanceTelephone, enMain: Boolean = false, changerMain: (Boolean) -> Unit = {}) {
    val etat by seance.etat.collectAsState()
    val ecran by seance.ecran.collectAsState()
    val telephone by seance.telephone.collectAsState()
    val relais by seance.relais.collectAsState()
    val fenetre = LocalView.current
    BackHandler { seance.arreter() }
    DisposableEffect(fenetre) {
        fenetre.keepScreenOn = true
        onDispose { fenetre.keepScreenOn = false }
    }

    val affiche = ecran
    val sansBoutons by seance.sansBoutons.collectAsState()
    val marges = if (telephone == true) Modifier.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)) else Modifier.safeDrawingPadding()
    Box(Modifier.fillMaxSize().background(Color.Black).then(marges)) {
        if (etat.etablie && affiche != null && telephone != true && !enMain) {
            PriseEnMain(seance, affiche, coupure = etat == EtatSeance.Reconnexion)
        } else {
            val attente = @Composable {
                CircularProgressIndicator()
                Text(
                    if (etat != EtatSeance.Accord) texteConnexion("Connexion…", relais)
                    else if (telephone == true) "En attente de l'accord sur le téléphone…" else "En attente de l'accord sur le PC…",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            }
            val image = telephone == true && etat.etablie && affiche != null
            SalleEnAttente(
                Modifier.fillMaxSize(), enMain = enMain, boutons = if (sansBoutons) HAUTEUR_BARRE else 0.dp, choisir = changerMain, appareil = Appareil(telephone, pleinEcran = image),
                telephone = { if (image) ImageMobile(seance, affiche, coupure = etat == EtatSeance.Reconnexion) else attente() },
            ) { attente() }
            // Une fois affiché, le téléphone aidé montre lui-même son clavier et de quoi arrêter l'aide.
            if (!image || sansBoutons) Barre(Modifier.align(Alignment.BottomCenter)) {
                if (image) BoutonsMobile(seance, Modifier.weight(1f)) else BoutonArreter(seance::arreter, Modifier.width(96.dp))
            }
        }
    }
}

@Composable
private fun PriseEnMain(seance: SeanceTelephone, ecran: EcranPc, coupure: Boolean) {
    val droits by seance.droits.collectAsState()
    val attente by seance.attente.collectAsState()
    val relais by seance.relais.collectAsState()
    val silence by seance.silence.collectAsState()
    val densite = LocalDensity.current
    val seuil = LocalViewConfiguration.current.touchSlop
    val vue = remember { Vue(100f, 100f, ecran.largeur, ecran.hauteur, with(densite) { BORDURE.toPx() }) }
    val salle = remember { Salle(vue) }
    val portee = rememberCoroutineScope()
    val gestes = remember { Gestes(vue, seuil, with(densite) { 32.dp.toPx() }, seance::agir) }
    var maintenues by remember { mutableStateOf(emptySet<Int>()) }
    var mouvement by remember { mutableIntStateOf(0) }
    val rotation = remember { Rotation(salle, portee) { mouvement++ } }
    var imageRecue by remember { mutableStateOf(false) }
    var touches by remember { mutableStateOf(false) }
    var legende by remember { mutableStateOf(false) }
    var choix by remember { mutableIntStateOf(0) }
    val vibration = LocalHapticFeedback.current
    LaunchedEffect(coupure) {
        // Le PC a tout relâché.
        if (coupure) gestes.oublier()
        maintenues = gestes.maintenues
    }
    LaunchedEffect(ecran) {
        vue.changerEcran(ecran.numero, ecran.largeur, ecran.hauteur)
        gestes.ecranAffiche(ecran.numero, ecran.total)
        mouvement++
    }
    LaunchedEffect(choix) {
        delay(ATTENTE_ECRAN_MS)
        gestes.abandonnerChoix()
    }
    if (legende) LegendeGestes { legende = false }

    Box {
        Box(
            Modifier.fillMaxSize().clipToBounds()
                .onSizeChanged {
                    vue.redimensionner(it.width.toFloat(), it.height.toFloat())
                    mouvement++
                }
                .pointerInput(Unit) {
                    suivreGestes(gestes, vibration, { vue.versEcran(it.x, it.y) == null }, rotation) {
                        mouvement++
                        maintenues = gestes.maintenues
                    }
                },
        ) {
            FondSalle(salle, vue, { mouvement })
            Ecran(seance, salle, { mouvement }) { imageRecue = true }
            Column(Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                when {
                    coupure -> Bulle(texteConnexion("Reconnexion…", relais))
                    !imageRecue -> Bulle("L'image arrive…")
                    silence -> Bulle(TEXTE_SILENCE)
                    else -> {
                        InformationPc(droits, attente)
                        AlerteRelais(relais)
                    }
                }
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).onSizeChanged {
                vue.reserver(it.height.toFloat())
                mouvement++
            },
        ) {
            if (touches) BarreTouches(gestes, maintenues) { maintenues = gestes.maintenues }
            Barre {
                val part = Modifier.weight(1f)
                Clavier(gestes, part) { maintenues = gestes.maintenues }
                BoutonBarre(R.drawable.touches, "Touches", part) { touches = !touches }
                BoutonEcran(ecran, part) {
                    gestes.choisirEcran(it)
                    choix++
                }
                MenuPlus(droits, { gestes.elever(); maintenues = gestes.maintenues }, gestes::redemarrer, part) { legende = true }
                BoutonArreter(seance::arreter, part)
            }
        }
    }
}

@Composable
internal fun Bulle(texte: String) = Text(
    texte,
    Modifier.padding(16.dp).background(Color(0xCC000000), MaterialTheme.shapes.small).padding(12.dp)
        .semantics { liveRegion = LiveRegionMode.Polite },
    color = Color.White,
)

internal const val TEXTE_SILENCE = "Connexion interrompue, un instant…"

internal fun texteConnexion(habituel: String, relais: ModeRelais) =
    if (relais == ModeRelais.INACTIF) habituel else "Connexion directe bloquée, sans doute par un VPN.\nMode relais en cours d'activation…"

/** Prévient quelques secondes que la séance passe désormais par le serveur. */
@Composable
internal fun AlerteRelais(relais: ModeRelais) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(relais) {
        visible = relais == ModeRelais.ACTIF
        delay(DUREE_RELAIS_MS)
        visible = false
    }
    if (visible) Bulle("Mode relais actif : l'aide passe par votre serveur.")
}

/** Ce que le parent doit faire, ou ce qu'il vient de répondre. */
@Composable
internal fun InformationPc(droits: Droits, attente: Boolean) {
    var refus by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(droits) {
        refus = when (droits) {
            Droits.REFUSE -> "Votre proche n'a pas accepté. La séance continue."
            Droits.ECHEC -> "Le passage en administrateur a échoué. La séance continue."
            else -> null
        }
        delay(DUREE_REFUS_MS)
        refus = null
    }
    val texte = when {
        droits == Droits.DEMANDE -> "Demandez à votre proche de cliquer sur Oui."
        attente -> "L'ordinateur attend une réponse de votre proche"
        else -> refus
    }
    if (texte != null) Bulle(texte)
}

@Composable
internal fun BarreTouches(gestes: Gestes, maintenues: Set<Int>, apres: () -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp)) {
        for ((nom, code) in MODIFICATRICES) {
            FilterChip(code in maintenues, { gestes.maintenir(code); apres() }, { Text(nom) })
        }
        for ((nom, code) in TOUCHES) {
            FilledTonalButton({ gestes.touche(code); apres() }) { Text(nom) }
        }
    }
}

@Composable
private fun Ecran(seance: SeanceTelephone, salle: Salle, mouvement: () -> Int, premiereImage: () -> Unit) {
    AndroidView(
        { VuePc(it, seance.egl.eglBaseContext, premiereImage).also(seance::afficher) },
        Modifier.fillMaxSize(),
        onRelease = {
            seance.masquer(it)
            it.liberer()
        },
    ) {
        // Lu ici pour replacer l'image à chaque mouvement, une fois la vue dimensionnée.
        mouvement().let { _ -> it.post { it.placer(salle.coins()) } }
    }
}

/** Champ invisible : ce qui y est tapé est aussitôt reproduit sur le PC. */
@Composable
internal fun Clavier(gestes: Gestes, modifier: Modifier = Modifier, apres: () -> Unit) {
    val saisie = remember { Saisie(gestes) }
    val foyer = remember { FocusRequester() }
    val clavier = LocalSoftwareKeyboardController.current
    val champ = remember { TextFieldState() }
    LaunchedEffect(champ) {
        snapshotFlow { champ.text.toString() }.collect {
            saisie.changer(it)
            if (it.length > 200 || it.endsWith('\n')) {
                champ.clearText()
                saisie.reprendre()
            }
            apres()
        }
    }
    BasicTextField(
        champ,
        Modifier.size(1.dp).alpha(0f).focusRequester(foyer).onPreviewKeyEvent {
            if (it.key == Key.Backspace && it.type == KeyEventType.KeyDown) saisie.effacerSiVide()
            false
        },
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Text),
    )
    val ouvrir = {
        foyer.requestFocus()
        clavier?.show()
        Unit
    }
    BoutonBarre(R.drawable.clavier, "Clavier", modifier, action = ouvrir)
}

internal val HAUTEUR_BARRE = 72.dp

/** Boutons posés sur la salle ou sur l'écran aidé. */
@Composable
internal fun Barre(modifier: Modifier = Modifier, boutons: @Composable RowScope.() -> Unit) =
    Row(modifier.fillMaxWidth().padding(8.dp), Arrangement.spacedBy(6.dp, Alignment.End), Alignment.CenterVertically, boutons)

@Composable
internal fun BoutonArreter(arreter: () -> Unit, modifier: Modifier) = BoutonBarre(R.drawable.arreter, "Arrêter", modifier, Color(0xFFB3261E), arreter)

/** Un doigt posé là où [horsEcran] est vrai fait tourner la salle, sans rien envoyer au PC. */
internal suspend fun PointerInputScope.suivreGestes(
    gestes: Gestes,
    vibration: HapticFeedback,
    horsEcran: (Offset) -> Boolean = { false },
    rotation: Rotation? = null,
    apres: () -> Unit,
) =
    awaitEachGesture {
        val premier = awaitFirstDown()
        val depart = premier.position
        val dansLaSalle = rotation != null && horsEcran(depart)
        var position = depart
        var deplace = false
        var deuxDoigts = false
        var long = false
        try {
            while (true) {
                val attente = premier.uptimeMillis + viewConfiguration.longPressTimeoutMillis - currentEvent.changes[0].uptimeMillis
                val evenement = if (deplace || deuxDoigts || long || dansLaSalle) awaitPointerEvent()
                else withTimeoutOrNull(attente.coerceAtLeast(1)) { awaitPointerEvent() }
                if (evenement == null) {
                    long = true
                    vibration.performHapticFeedback(HapticFeedbackType.LongPress)
                    gestes.appuiLong(depart.x, depart.y)
                    continue
                }
                val doigts = evenement.changes.filter { it.pressed }
                if (doigts.isEmpty()) {
                    // Android signale un geste interrompu par un relâchement déjà consommé.
                    if (evenement.changes.none { it.isConsumed }) {
                        if (long) gestes.finAppuiLong()
                        else if (!deplace && !deuxDoigts && !dansLaSalle) gestes.toucher(depart.x, depart.y, premier.uptimeMillis)
                    }
                    break
                }
                if (doigts.size >= 2 && !long) {
                    val milieu = (doigts[0].position + doigts[1].position) / 2f
                    val ecart = (doigts[0].position - doigts[1].position).getDistance()
                    if (deuxDoigts) gestes.deuxDoigts(milieu.x, milieu.y, ecart)
                    else {
                        rotation?.redresser()
                        gestes.debutDeuxDoigts(milieu.x, milieu.y, ecart)
                    }
                    deuxDoigts = true
                } else if (!deuxDoigts) {
                    val doigt = doigts.firstOrNull { it.id == premier.id }?.position ?: position
                    if (long) {
                        gestes.appuiLongGlisse(doigt.x, doigt.y)
                    } else if (deplace || (doigt - depart).getDistance() > viewConfiguration.touchSlop) {
                        deplace = true
                        val ecart: Offset = doigt - position
                        if (dansLaSalle) rotation?.tourner(ecart.x, ecart.y) else gestes.glisser(ecart.x, ecart.y)
                    }
                    if (deplace || long) position = doigt
                }
                evenement.changes.forEach { it.consume() }
                apres()
            }
        } finally {
            gestes.annulerAppuiLong()
            rotation?.relacher()
            apres()
        }
    }
