package depano.gestes

import kotlin.math.floor
import kotlin.math.min
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Transmet le doigt de l'aidant à un téléphone : ce qui est touché ici l'est là-bas, au même endroit et au même rythme. */
class Doigt(private val envoyer: (String) -> Unit) {
    private var largeurEcran = 1
    private var hauteurEcran = 1
    private var pose = false

    /** Place de l'écran du téléphone aidé dans la vue. */
    var cadre = Cadre(0f, 0f, 1f, 1f)
        private set

    fun placer(largeurVue: Float, hauteurVue: Float, largeurEcran: Int, hauteurEcran: Int) {
        // Un geste commencé avant une rotation ne vise plus rien.
        if (largeurEcran != this.largeurEcran || hauteurEcran != this.hauteurEcran) abandonner()
        this.largeurEcran = largeurEcran
        this.hauteurEcran = hauteurEcran
        val echelle = min(largeurVue / largeurEcran, hauteurVue / hauteurEcran)
        val (l, h) = largeurEcran * echelle to hauteurEcran * echelle
        cadre = Cadre((largeurVue - l) / 2, (hauteurVue - h) / 2, (largeurVue + l) / 2, (hauteurVue + h) / 2)
    }

    fun poser(x: Float, y: Float) {
        if (!cadre.contient(x, y)) return
        pose = true
        deplacer(x, y)
        bouton(true)
    }

    fun bouger(x: Float, y: Float) {
        if (pose) deplacer(x, y)
    }

    fun lever() {
        if (pose) bouton(false)
        pose = false
    }

    /** Le geste n'est pas joué sur l'autre téléphone. */
    fun abandonner() {
        pose = false
    }

    /** [bouton] : retour, accueil ou recents. */
    fun systeme(bouton: String) = message("systeme") { put("a", bouton) }

    private fun deplacer(x: Float, y: Float) = message("deplacer") {
        put("x", floor((x - cadre.gauche) / cadre.largeur * largeurEcran).toInt().coerceIn(0, largeurEcran - 1))
        put("y", floor((y - cadre.haut) / cadre.hauteur * hauteurEcran).toInt().coerceIn(0, hauteurEcran - 1))
    }

    private fun bouton(bas: Boolean) = message("bouton") { put("b", "gauche"); put("bas", bas) }

    private fun message(type: String, champs: JsonObjectBuilder.() -> Unit) = envoyer(buildJsonObject { put("t", type); champs() }.toString())
}
