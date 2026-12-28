package depano.verification

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Mot de passe de l'aidant gardé par l'appareil aidé : seulement ce qui permet de le vérifier. */
class MotDePasseAidant private constructor(val sel: ByteArray, private val cle: ByteArray) {
    /** Secret de la vérification mutuelle, propre à ce code. */
    fun secret(code: String) = MotDePasse.secret(cle, code)

    /** Calcul long, à faire hors du fil de l'interface. */
    fun correspond(motDePasse: String): Boolean = MessageDigest.isEqual(cle, MotDePasse.deriver(motDePasse, sel))

    fun ecrire(): String = Base64.getEncoder().run { "${encodeToString(sel)}:${encodeToString(cle)}" }

    companion object {
        private const val TAILLE_SEL = 16
        private const val TAILLE_CLE = 32

        /** Calcul long, à faire hors du fil de l'interface. */
        fun creer(motDePasse: String): MotDePasseAidant {
            val sel = ByteArray(TAILLE_SEL).also(SecureRandom()::nextBytes)
            return MotDePasseAidant(sel, MotDePasse.deriver(motDePasse, sel))
        }

        /** Renvoie null si le texte n'a pas été produit par [ecrire]. */
        fun lire(texte: String): MotDePasseAidant? = try {
            val (sel, cle) = texte.split(":").map(Base64.getDecoder()::decode).also { require(it.size == 2) }
            if (sel.size == TAILLE_SEL && cle.size == TAILLE_CLE) MotDePasseAidant(sel, cle) else null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
