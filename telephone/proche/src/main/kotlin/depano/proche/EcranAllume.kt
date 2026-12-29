package depano.proche

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager

/**
 * Empêche l'écran de s'éteindre, même quand Dépano C est en arrière-plan.
 * Samsung annule un maintien continu demandé par une application qui n'est pas à l'écran. Chaque maintien est donc bref,
 * et sa fin compte comme une activité : le délai de mise en veille repart de zéro.
 */
class EcranAllume(contexte: Context) {
    private val repetition = Handler(Looper.getMainLooper())

    @Suppress("DEPRECATION")
    private val veille = contexte.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ON_AFTER_RELEASE, "depano:ecran").apply { setReferenceCounted(false) }

    fun garder() {
        repetition.removeCallbacksAndMessages(null)
        veille.acquire(MAINTIEN_MS)
        repetition.postDelayed(::garder, PERIODE_MS)
    }

    fun laisser() {
        repetition.removeCallbacksAndMessages(null)
        if (veille.isHeld) veille.release()
    }

    private companion object {
        const val MAINTIEN_MS = 1_000L

        /** Le délai de veille le plus court est de 15 secondes. */
        const val PERIODE_MS = 5_000L
    }
}
