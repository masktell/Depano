package depano.aide

data class Point(val x: Int, val y: Int)

/** Un seul point : le doigt reste posé. [duree] est en millisecondes. */
data class Trait(val points: List<Point>, val duree: Long)

/** Traits qui s'enchaînent sans lever le doigt. */
data class GesteTactile(val traits: List<Trait>)

/** Traduit les actions de l'aidant en gestes du doigt. [hauteur] est celle de l'écran. */
class Toucher(private val hauteur: () -> Int, private val jouer: (GesteTactile) -> Unit) {
    private class Appui(val depart: Point, val instant: Long?) {
        val points = mutableListOf(depart)
        var premierDeplacement: Long? = null
        var dernier = instant
    }

    private var position: Point? = null
    private var appui: Appui? = null

    fun recevoir(action: Action) {
        when (action) {
            is Deplacer -> {
                val p = Point(action.x, action.y)
                position = p
                appui?.let {
                    if (p == it.points.last()) return
                    if (it.premierDeplacement == null) it.premierDeplacement = action.instant
                    it.points += p
                    it.dernier = action.instant
                }
            }
            is Bouton -> when {
                action.droit -> if (action.bas) position?.let { tenir(it, APPUI_LONG_MS) }
                action.bas -> appui = position?.let { Appui(it, action.instant) }
                else -> appui?.let { finir(it, action.instant) }.also { appui = null }
            }
            is Molette -> position?.let {
                val arrivee = (it.y + hauteur() / 10 * action.delta / CRAN).coerceIn(0, hauteur() - 1)
                jouer(GesteTactile(listOf(Trait(listOf(it, Point(it.x, arrivee)), DEFILEMENT_MS))))
            }
            is Touche, is Texte, is Systeme -> Unit
        }
    }

    /** Abandonne le geste en cours, par exemple quand la connexion est coupée. */
    fun oublier() {
        appui = null
    }

    private fun tenir(p: Point, duree: Long) = jouer(GesteTactile(listOf(Trait(listOf(p), duree))))

    private fun finir(appui: Appui, fin: Long?) {
        val debut = appui.instant ?: 0
        val duree = ((fin ?: 0) - debut).coerceIn(DUREE_MINIMUM_MS, DUREE_MAXIMUM_MS)
        if (appui.points.size == 1) return tenir(appui.depart, duree)
        val attente = ((appui.premierDeplacement ?: 0) - debut).coerceIn(0, DUREE_MAXIMUM_MS)
        // Un doigt posé longtemps avant de bouger saisit ce qu'il touche.
        jouer(
            GesteTactile(
                if (attente < APPUI_LONG_MINIMUM_MS) listOf(Trait(appui.points.toList(), duree))
                else listOf(Trait(listOf(appui.depart), attente), Trait(appui.points.toList(), (duree - attente).coerceAtLeast(DUREE_MINIMUM_MS))),
            ),
        )
    }

    private companion object {
        const val CRAN = 120
        const val DEFILEMENT_MS = 120L
        const val APPUI_LONG_MS = 700L
        const val APPUI_LONG_MINIMUM_MS = 400L
        const val DUREE_MINIMUM_MS = 50L
        const val DUREE_MAXIMUM_MS = 10_000L
    }
}

/** Contenu d'un champ de texte. Une sélection inconnue vaut -1 : l'écriture se fait alors à la fin. */
data class Champ(val texte: String, val fin: Int, val debut: Int = fin) {
    private val bornes get() = if (debut !in 0..texte.length || fin !in 0..texte.length) texte.length to texte.length else minOf(debut, fin) to maxOf(debut, fin)

    fun inserer(ajout: String): Champ = bornes.let { (a, b) -> Champ(texte.replaceRange(a, b, ajout), a + ajout.length) }

    /** Efface la sélection, ou le caractère qui précède. */
    fun effacer(): Champ {
        val (a, b) = bornes
        val debut = when {
            a < b || a == 0 -> a
            else -> texte.offsetByCodePoints(a, -1)
        }
        return Champ(texte.removeRange(debut, b), debut)
    }
}
