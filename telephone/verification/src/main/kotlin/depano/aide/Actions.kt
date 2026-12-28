package depano.aide

import depano.verification.entier
import depano.verification.lire
import depano.verification.texte
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull

/** Action envoyée par l'aidant, déjà vérifiée. [instant] est en millisecondes, selon son horloge. */
sealed interface Action {
    val instant: Long?
}

data class Deplacer(val x: Int, val y: Int, override val instant: Long? = null) : Action
data class Bouton(val droit: Boolean, val bas: Boolean, override val instant: Long? = null) : Action
data class Molette(val delta: Int, override val instant: Long? = null) : Action
data class Touche(val code: Int, val bas: Boolean, override val instant: Long? = null) : Action
data class Texte(val valeur: String, override val instant: Long? = null) : Action

enum class BoutonSysteme { RETOUR, ACCUEIL, RECENTS }
data class Systeme(val bouton: BoutonSysteme, override val instant: Long? = null) : Action

private const val TEXTE_MAXIMUM = 1000
private const val INSTANT_MAXIMUM = 1L shl 50

/** Renvoie null si le message n'est pas valide, ou ne concerne pas un téléphone. */
fun lireAction(json: String): Action? {
    val m = lire(json)
    fun booleen(champ: String) = (m[champ] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
    val instant = m["i"]?.let { i ->
        (i as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull?.takeIf { it in 0..INSTANT_MAXIMUM } ?: return null
    }
    return when (m.texte("t")) {
        "deplacer" -> Deplacer(m.entier("x") ?: return null, m.entier("y") ?: return null, instant)
        "bouton" -> Bouton(
            when (m.texte("b")) { "gauche" -> false; "droit" -> true; else -> return null }, booleen("bas") ?: return null, instant,
        )
        "molette" -> Molette(m.entier("d") ?: return null, instant)
        "touche" -> Touche(m.entier("c")?.takeIf { it in 1..254 } ?: return null, booleen("bas") ?: return null, instant)
        "texte" -> Texte(m.texte("v")?.takeIf { it.length in 1..TEXTE_MAXIMUM } ?: return null, instant)
        "systeme" -> Systeme(BoutonSysteme.entries.firstOrNull { it.name.lowercase() == m.texte("a") } ?: return null, instant)
        else -> null
    }
}

/**
 * Écarte les actions trop vieilles. Le canal garde celles faites pendant une coupure et les livre d'un
 * coup au retour, sur un écran qui a pu changer.
 */
class Fraicheur {
    // Les deux horloges n'ont pas la même origine : le plus petit écart observé sert de référence.
    private var ecartMinimum = Long.MAX_VALUE

    fun accepter(action: Action, reception: Long): Boolean {
        val ecart = reception - (action.instant ?: return true)
        ecartMinimum = minOf(ecartMinimum, ecart)
        return ecart - ecartMinimum <= RETARD_MAXIMUM_MS || action is Bouton && !action.bas || action is Touche && !action.bas
    }

    private companion object {
        const val RETARD_MAXIMUM_MS = 2_000L
    }
}
