package depano.application

import androidx.compose.ui.unit.Dp
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInOutCubic
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import depano.gestes.Cadre
import depano.gestes.Presentation
import depano.gestes.Salle
import depano.gestes.Vue
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal val BORDURE = 5.dp
private const val RETOUR_MS = 650
private const val ARRIVEE_MS = 2800
private const val CHARGEMENT_MAXIMUM_MS = 3_000L

/** Éloignement de l'aidant à l'ouverture. */
private const val RECUL = 0.5f
private const val FONDU_MS = 220
private const val PAUSE_PHOTO_MS = 100L

/** Écran allumé, nettement plus clair que son cadre. */
private val FOND_ECRAN = listOf(Color(0xFF24527A), Color(0xFF16365A))
private val CONTOUR_ECRAN = Color(0xFF5FB4C8)

/** Fait tourner la salle sous le doigt, puis ramène l'aidant face à l'écran, à sa place. */
class Rotation(private val salle: Salle, private val portee: CoroutineScope, private val apres: () -> Unit) {
    private var retour: Job? = null

    fun tourner(dx: Float, dy: Float) {
        retour?.cancel()
        salle.tourner(dx, dy)
        apres()
    }

    /** Un nouveau geste à deux doigts règle lui-même l'éloignement. */
    fun redresser() = revenir(1f)

    fun relacher() = revenir(salle.vue.zoom)

    /** Rapproche l'aidant de l'écran, à l'ouverture. Un geste prend aussitôt la main. */
    fun arriver() = revenir(salle.vue.zoom, ARRIVEE_MS, EaseInOutCubic)

    fun arreter() {
        retour?.cancel()
    }

    private fun revenir(zoom: Float, duree: Int = RETOUR_MS, allure: Easing = FastOutSlowInEasing) {
        retour?.cancel()
        if (!salle.tournee && zoom >= 1f) return
        retour = portee.launch {
            val (lacet, tangage) = salle.lacet to salle.tangage
            animate(1f, 0f, animationSpec = tween(duree, easing = allure)) { reste, _ ->
                salle.orienter(lacet * reste, tangage * reste)
                if (zoom < 1f) salle.vue.rapprocher(1f - (1f - zoom) * reste)
                apres()
            }
        }
    }
}

/**
 * Appareil aidé pendant une séance. [telephone] est null tant qu'il n'est pas connu. Avec [pleinEcran], le contenu du
 * smartphone occupe tout son écran.
 */
internal data class Appareil(val telephone: Boolean?, val pleinEcran: Boolean = false)

/** Redessiné quand [mouvement] change, sans rien recomposer. */
@Composable
internal fun FondSalle(salle: Salle, vue: Vue, mouvement: () -> Int, prete: () -> Unit = {}, creee: (VueSalle) -> Unit = {}) = AndroidView(
    { VueSalle(it, prete).also(creee) },
    Modifier.fillMaxSize(),
    onRelease = VueSalle::liberer,
) { mouvement().let { _ -> it.placer(salle, vue) } }

/**
 * Salle sans PC : [contenu] s'affiche sur l'écran. Pendant un mouvement, la salle en dessine elle-même une image, qui ne
 * peut donc pas se décaler. Avec [arrivee], l'aidant est d'abord en retrait et s'approche une fois la salle chargée.
 * Quand le clavier s'ouvre, l'ensemble remonte juste assez pour que l'écran reste visible.
 *
 * Avec [telephone], toucher le smartphone de la salle le fait prendre en main : son écran montre alors ce contenu, et
 * toucher l'ordinateur, en veille en haut de la vue, le fait reposer. [enMain] dit lequel des deux est choisi. Avec [appareil],
 * la salle passe d'elle-même à l'appareil aidé, et le doigt n'en change plus.
 */
@Composable
internal fun SalleEnAttente(
    modifier: Modifier = Modifier,
    arrivee: Boolean = false,
    enMain: Boolean = false,
    choisir: (telephone: Boolean) -> Unit = {},
    appareil: Appareil? = null,
    telephone: (@Composable ColumnScope.() -> Unit)? = null,
    boutons: Dp = 0.dp,
    contenu: @Composable ColumnScope.() -> Unit,
) {
    val densite = LocalDensity.current
    val portee = rememberCoroutineScope()
    val foyer = LocalFocusManager.current
    var mouvement by remember { mutableIntStateOf(0) }
    var dimensions by remember { mutableStateOf(IntSize.Zero) }
    var vueSalle by remember { mutableStateOf<VueSalle?>(null) }
    // Vrai quand la salle montre l'image du contenu à la place du contenu.
    var remplace by remember { mutableStateOf(arrivee || enMain) }
    val chargee = remember { CompletableDeferred<Unit>() }
    val image = rememberGraphicsLayer()
    val changements = remember { Channel<Unit>(Channel.CONFLATED) }
    val vue = remember { Vue(100f, 100f, 1920, 1080, with(densite) { BORDURE.toPx() }).also { if (arrivee && !enMain) it.rapprocher(RECUL) } }
    val salle = remember { Salle(vue) }
    val rotation = remember { Rotation(salle, portee) { mouvement++ } }
    LaunchedEffect(boutons) {
        vue.reserver(with(densite) { boutons.toPx() })
        if (enMain) salle.presenter(1f)
        mouvement++
    }
    LaunchedEffect(Unit) {
        if (!arrivee || enMain) return@LaunchedEffect
        withTimeoutOrNull(CHARGEMENT_MAXIMUM_MS) { chargee.await() }
        rotation.arriver()
    }
    // Vrai pendant que la main prend ou repose le smartphone.
    var enMouvement by remember { mutableStateOf(false) }
    val choix by rememberUpdatedState(choisir)
    val tenu by rememberUpdatedState(enMain)
    fun changer(prendre: Boolean) {
        val salleVisible = vueSalle ?: return
        if (enMouvement || tenu == prendre || (prendre && (salle.tournee || vue.zoom != 1f))) return
        foyer.clearFocus()
        rotation.arreter()
        enMouvement = true
        salleVisible.jouer(prendre) { instant ->
            salle.presenter(Presentation.partDuTrajet(instant))
            mouvement++
            if (instant == (if (prendre) Presentation.FIN else 0f)) {
                choix(prendre)
                enMouvement = false
            }
        }
    }
    BackHandler(enMain && appareil == null) { changer(false) }
    LaunchedEffect(appareil?.telephone, enMain, vueSalle) {
        val voulu = appareil?.telephone ?: return@LaunchedEffect
        if (voulu == enMain || vueSalle == null) return@LaunchedEffect
        withTimeoutOrNull(CHARGEMENT_MAXIMUM_MS) { chargee.await() }
        changer(voulu)
    }
    /** Renvoie faux si l'image est à reprendre. */
    suspend fun photographier(): Boolean {
        val salleVisible = vueSalle ?: return false
        // Une image prise avant la mise en place de l'écran serait floue et incomplète.
        val attendue = IntSize((vue.largeur / vue.zoom).roundToInt(), (vue.hauteur / vue.zoom).roundToInt())
        if (dimensions == IntSize.Zero || abs(image.size.width - attendue.width) > 2 || abs(image.size.height - attendue.height) > 2) return false
        val photo = image.toImageBitmap().asAndroidBitmap()
        // OpenGL ne lit pas une image restée dans la mémoire graphique.
        salleVisible.afficher(withContext(Dispatchers.Default) { photo.copy(Bitmap.Config.ARGB_8888, false) })
        return true
    }
    LaunchedEffect(vueSalle, dimensions) {
        // À chaque changement du contenu, pour que l'image soit prête avant tout mouvement.
        changements.trySend(Unit)
        for (c in changements) {
            if (!photographier()) changements.trySend(Unit)
            delay(PAUSE_PHOTO_MS)
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { mouvement.let { _ -> salle.tournee || vue.zoom != 1f } }.collect { remplace = it }
    }
    val clavier = WindowInsets.ime.exclude(WindowInsets.navigationBars).getBottom(densite)
    Box(
        modifier.clipToBounds()
            .onSizeChanged {
                vue.redimensionner(it.width.toFloat(), it.height.toFloat())
                if (tenu) salle.presenter(1f)
                dimensions = it
                mouvement++
            }
            .offset {
                val haut = dimensions.let { _ -> (vue.hauteurVue - vue.hauteur / vue.zoom) / 2 }
                IntOffset(0, if (tenu) 0 else -(clavier - haut).coerceIn(0f, haut.coerceAtLeast(0f)).roundToInt())
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val premier = awaitFirstDown(requireUnconsumed = false)
                    if (enMouvement || tenu) return@awaitEachGesture
                    val surLeSmartphone = telephone != null && appareil == null && salle.smartphone()?.contient(premier.position.x, premier.position.y) == true
                    var parcouru = 0f
                    val dansLaSalle = vue.versEcran(premier.position.x, premier.position.y) == null
                    // Certains changements, comme le curseur, ne redessinent pas tout le contenu.
                    changements.trySend(Unit)
                    if (dansLaSalle) foyer.clearFocus()
                    var ecart = 0f
                    try {
                        while (true) {
                            val doigts = awaitPointerEvent().changes.filter { it.pressed }
                            if (doigts.isEmpty()) break
                            if (doigts.size >= 2) {
                                val nouveau = (doigts[0].position - doigts[1].position).getDistance()
                                if (ecart == 0f) rotation.redresser()
                                else if (nouveau > 0f) {
                                    vue.rapprocher((vue.zoom * nouveau / ecart).coerceAtMost(1f))
                                    mouvement++
                                }
                                ecart = nouveau
                                doigts.forEach { it.consume() }
                            } else if (ecart == 0f && dansLaSalle) {
                                val deplacement = doigts[0].position - doigts[0].previousPosition
                                parcouru += deplacement.getDistance()
                                // Un doigt posé sur le smartphone bouge toujours un peu.
                                if (!surLeSmartphone || parcouru > viewConfiguration.touchSlop) rotation.tourner(deplacement.x, deplacement.y)
                            }
                        }
                    } finally {
                        rotation.relacher()
                    }
                    if (surLeSmartphone && ecart == 0f && parcouru <= viewConfiguration.touchSlop) changer(true)
                }
            },
    ) {
        FondSalle(salle, vue, { mouvement }, { chargee.complete(Unit) }) {
            it.montrerSmartphone(enMain)
            vueSalle = it
        }
        dimensions.let { _ ->
            // Place de l'écran au repos.
            val (largeur, hauteur) = vue.largeur / vue.zoom to vue.hauteur / vue.zoom
            Column(
                Modifier.offset { IntOffset(((vue.largeurVue - largeur) / 2).roundToInt(), ((vue.hauteurVue - hauteur) / 2).roundToInt()) }
                    .size(with(densite) { largeur.toDp() }, with(densite) { hauteur.toDp() })
                    .drawWithContent {
                        image.record { this@drawWithContent.drawContent() }
                        if (!remplace) {
                            drawLayer(image)
                            changements.trySend(Unit)
                        }
                    }
                    .background(Brush.radialGradient(FOND_ECRAN))
                    .then(if (enMain || enMouvement) Modifier.clearAndSetSemantics {} else Modifier),
                Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                Alignment.CenterHorizontally,
            ) {
                MaterialTheme(MaterialTheme.colorScheme.copy(outline = CONTOUR_ECRAN)) { contenu() }
            }
            if (telephone != null && appareil == null && !enMain && !enMouvement) {
                // Pour les lecteurs d'écran : le toucher lui-même est reconnu avec les gestes de la salle.
                mouvement.let { _ -> salle.smartphone() }?.let {
                    Box(Modifier.placer(it, densite).semantics {
                        contentDescription = "Aider un téléphone"
                        role = Role.Button
                        onClick { changer(true); true }
                    })
                }
            }
        }
        if (telephone != null && appareil == null && (enMain || enMouvement)) {
            Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Revenir à l'ordinateur") { changer(false) })
        }
        AnimatedVisibility(telephone != null && enMain && !enMouvement, enter = fadeIn(tween(FONDU_MS)), exit = fadeOut(tween(FONDU_MS))) {
            Box(Modifier.fillMaxSize()) {
                val (images, ecran) = dimensions.let { _ -> Presentation(salle, 1f).let { it.image to it.ecran } }
                val contexte = LocalContext.current
                // Les bouts des doigts restent devant le contenu.
                val doigts by produceState<ImageBitmap?>(null) {
                    value = withContext(Dispatchers.IO) { contexte.assets.open("salle/doigts.webp").use(BitmapFactory::decodeStream) }?.asImageBitmap()
                }
                Column(
                    Modifier.placer(ecran, densite).pointerInput(Unit) { detectTapGestures {} }.clipToBounds().drawWithContent {
                        drawContent()
                        doigts?.let {
                            drawImage(
                                it,
                                dstOffset = IntOffset((images.gauche - ecran.gauche).roundToInt(), (images.haut - ecran.haut).roundToInt()),
                                dstSize = IntSize(images.largeur.roundToInt(), images.hauteur.roundToInt()),
                            )
                        }
                    }.background(Brush.radialGradient(FOND_ECRAN))
                        // Le clavier recouvre le bas du smartphone : le contenu se place au-dessus.
                        .then(
                            if (appareil?.pleinEcran == true) Modifier
                            else Modifier.padding(bottom = with(densite) { (clavier - (vue.hauteurVue - ecran.bas)).coerceIn(0f, ecran.hauteur * .7f).toDp() })
                                .padding(horizontal = 18.dp, vertical = 24.dp),
                        ),
                    Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
                    Alignment.CenterHorizontally,
                ) {
                    MaterialTheme(MaterialTheme.colorScheme.copy(outline = CONTOUR_ECRAN)) { telephone?.invoke(this) }
                }
            }
        }
    }
}

private fun Modifier.placer(cadre: Cadre, densite: Density) = offset { IntOffset(cadre.gauche.roundToInt(), cadre.haut.roundToInt()) }
    .size(with(densite) { cadre.largeur.toDp() }, with(densite) { cadre.hauteur.toDp() })
