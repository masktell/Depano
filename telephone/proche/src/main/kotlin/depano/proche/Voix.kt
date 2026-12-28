package depano.proche

import android.content.Context
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** Lit les gestes à voix haute, même quand le proche est dans les Paramètres. */
class Voix(contexte: Context) {
    /** Vrai si le téléphone n'a pas de voix française. */
    var absente by mutableStateOf(false)
        private set

    private var gestes: List<String>? = null
    private val moteur: TextToSpeech = TextToSpeech(contexte.applicationContext) { preparer(it == TextToSpeech.SUCCESS) }

    private fun preparer(trouve: Boolean) {
        absente = !trouve || moteur.setLanguage(Locale.FRANCE) < TextToSpeech.LANG_AVAILABLE
        moteur.setSpeechRate(VITESSE)
        // La lecture a pu être demandée pendant la préparation.
        gestes?.let { if (!absente) dire(it, PAUSE_ICI_MS) }
    }

    fun lire(textes: List<String>) {
        gestes = textes
        dire(textes, PAUSE_ICI_MS)
    }

    /** Reprend du début, plus lentement, si le proche a déjà demandé la lecture de cette page. */
    fun accompagner() {
        gestes?.let { dire(it, PAUSE_PARAMETRES_MS) }
    }

    fun taire() {
        moteur.stop()
    }

    fun oublier() {
        gestes = null
        taire()
    }

    fun fermer() = moteur.shutdown()

    private fun dire(textes: List<String>, pause: Long) {
        moteur.stop()
        textes.forEachIndexed { i, texte ->
            moteur.speak("${i + 1}. $texte", TextToSpeech.QUEUE_ADD, null, "geste$i")
            moteur.playSilentUtterance(pause, TextToSpeech.QUEUE_ADD, "pause$i")
        }
    }

    private companion object {
        const val VITESSE = 0.9f
        const val PAUSE_ICI_MS = 1_200L

        /** Le temps de faire le geste. */
        const val PAUSE_PARAMETRES_MS = 6_000L
    }
}
