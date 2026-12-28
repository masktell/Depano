package depano.gestes

import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Traduit les gestes en actions sur le PC. [seuil] est le déplacement à partir duquel un doigt a
 * bougé et [pasMolette] celui d'un cran de molette, dans l'unité de la vue.
 */
class Gestes(
    private val vue: Vue,
    private val seuil: Float,
    private val pasMolette: Float,
    private val envoyer: (String) -> Unit,
) {
    private class Clic(val x: Float, val y: Float, val instant: Long, val position: Position)
    private class AppuiLong(val x: Float, val y: Float, val position: Position, var glisse: Boolean = false)
    private enum class Mode { INDECIS, MOLETTE, ZOOM }
    private class DeuxDoigts(var x: Float, var y: Float, var ecart: Float, val position: Position?) {
        var mode = Mode.INDECIS
    }

    private var dernierClic: Clic? = null
    private var appuiLong: AppuiLong? = null
    private var deuxDoigts: DeuxDoigts? = null

    /** Écran demandé au PC, pas encore affiché : aucune action de souris ne part d'ici là. */
    private var ecranAttendu: Int? = null

    /** Touches gardées enfoncées pour la suivante. */
    var maintenues: Set<Int> = emptySet()
        private set

    /** [instant] est en millisecondes. Deux touchers rapprochés font un double-clic. */
    fun toucher(x: Float, y: Float, instant: Long) {
        val touchee = vue.versEcran(x, y) ?: return
        val precedent = dernierClic?.takeIf {
            instant - it.instant <= DOUBLE_CLIC_MS && hypot(x - it.x, y - it.y) <= seuil * 4
        }
        // Windows n'accepte un double-clic qu'au même endroit.
        val position = precedent?.position ?: touchee
        dernierClic = if (precedent == null) Clic(x, y, instant, position) else null
        deplacer(position)
        cliquer("gauche")
    }

    /** Un appui long relâché sur place fait un clic droit ; déplacé, il fait glisser l'objet touché. */
    fun appuiLong(x: Float, y: Float) {
        appuiLong = vue.versEcran(x, y)?.let { AppuiLong(x, y, it) }
    }

    fun appuiLongGlisse(x: Float, y: Float) {
        val appui = appuiLong ?: return
        if (!appui.glisse) {
            if (hypot(x - appui.x, y - appui.y) < seuil) return
            appui.glisse = true
            deplacer(appui.position)
            bouton("gauche", true)
        }
        deplacer(vue.versEcranLePlusProche(x, y))
    }

    fun finAppuiLong() {
        val appui = appuiLong ?: return
        appuiLong = null
        if (appui.glisse) {
            bouton("gauche", false)
        } else {
            deplacer(appui.position)
            cliquer("droit")
        }
    }

    /** Abandonne l'appui long sans cliquer ; un objet en cours de glissement est lâché. */
    fun annulerAppuiLong() {
        if (appuiLong?.glisse == true) bouton("gauche", false)
        appuiLong = null
    }

    /** Après une coupure, le PC a tout relâché : rien n'est à envoyer. */
    fun oublier() {
        appuiLong = null
        dernierClic = null
        maintenues = emptySet()
        ecranAttendu = null
    }

    fun choisirEcran(numero: Int) {
        annulerAppuiLong()
        dernierClic = null
        ecranAttendu = numero
        message("choisir") { put("n", numero) }
    }

    /** À appeler à chaque annonce du PC. */
    fun ecranAffiche(numero: Int, total: Int) {
        if (ecranAttendu.let { it == numero || it != null && it > total }) ecranAttendu = null
    }

    /** Le PC n'a pas répondu : l'écran affiché reste le bon. */
    fun abandonnerChoix() {
        ecranAttendu = null
    }

    /** Demande au PC les droits administrateur. */
    fun elever() {
        relacherMaintenues()
        message("elever") {}
    }

    fun redemarrer() = message("redemarrer") {}

    fun glisser(dx: Float, dy: Float) = vue.glisser(dx, dy)

    /** [ecart] est la distance entre les doigts, [x] et [y] leur milieu. */
    fun debutDeuxDoigts(x: Float, y: Float, ecart: Float) {
        deuxDoigts = DeuxDoigts(x, y, ecart, vue.versEcran(x, y))
    }

    fun deuxDoigts(x: Float, y: Float, ecart: Float) {
        val d = deuxDoigts ?: return
        if (d.mode == Mode.INDECIS) {
            d.mode = when {
                abs(ecart - d.ecart) >= seuil * 2 -> Mode.ZOOM
                abs(y - d.y) >= seuil -> Mode.MOLETTE
                else -> return
            }
            if (d.mode == Mode.MOLETTE) d.position?.let(::deplacer)
        }
        if (d.mode == Mode.ZOOM) {
            if (d.ecart > 0 && ecart > 0) vue.zoomer(ecart / d.ecart, x, y)
            vue.glisser(x - d.x, y - d.y)
            d.x = x
            d.y = y
            d.ecart = ecart
        } else if (d.position != null) {
            // Le contenu suit les doigts, comme sur le téléphone.
            val crans = ((y - d.y) / pasMolette).toInt()
            repeat(abs(crans)) { souris("molette") { put("d", if (crans > 0) CRAN else -CRAN) } }
            d.y += crans * pasMolette
        }
    }

    fun touche(code: Int) {
        frapper(code)
        relacherMaintenues()
    }

    /** Garde la touche enfoncée jusqu'à la prochaine, ou la relâche si elle l'est déjà. */
    fun maintenir(code: Int) {
        val enfoncer = code !in maintenues
        maintenues = if (enfoncer) maintenues + code else maintenues - code
        touche(code, enfoncer)
    }

    fun texte(texte: String) {
        val raccourci = texte.singleOrNull()?.uppercaseChar()
        if (maintenues.isNotEmpty() && raccourci != null && (raccourci in 'A'..'Z' || raccourci in '0'..'9')) {
            touche(raccourci.code)
            return
        }
        texte.split('\n').forEachIndexed { i, ligne ->
            if (i > 0) frapper(ENTREE)
            var debut = 0
            while (debut < ligne.length) {
                var fin = minOf(debut + TEXTE_MAXIMUM, ligne.length)
                // Un émoji occupe deux unités, qui ne se séparent pas.
                if (fin < ligne.length && ligne[fin - 1].isHighSurrogate()) fin--
                message("texte") { put("v", ligne.substring(debut, fin)) }
                debut = fin
            }
        }
        relacherMaintenues()
    }

    private fun relacherMaintenues() {
        maintenues.forEach { touche(it, false) }
        maintenues = emptySet()
    }

    private fun frapper(code: Int) {
        touche(code, true)
        touche(code, false)
    }

    private fun cliquer(quel: String) {
        bouton(quel, true)
        bouton(quel, false)
    }

    private fun deplacer(p: Position) = souris("deplacer") { put("x", p.x); put("y", p.y) }
    private fun bouton(quel: String, bas: Boolean) = souris("bouton") { put("b", quel); put("bas", bas) }
    private fun touche(code: Int, bas: Boolean) = message("touche") { put("c", code); put("bas", bas) }

    private fun souris(type: String, champs: JsonObjectBuilder.() -> Unit) {
        if (ecranAttendu == null) message(type, champs)
    }

    private fun message(type: String, champs: JsonObjectBuilder.() -> Unit) =
        envoyer(buildJsonObject { put("t", type); champs() }.toString())

    companion object {
        const val MAJ = 16
        const val CTRL = 17
        const val ALT = 18
        const val ENTREE = 13
        private const val CRAN = 120
        private const val DOUBLE_CLIC_MS = 400
        private const val TEXTE_MAXIMUM = 1000
    }
}
