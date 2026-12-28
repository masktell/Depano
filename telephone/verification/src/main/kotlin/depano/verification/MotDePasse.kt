package depano.verification

import java.text.Normalizer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

/** Mêmes calculs que MotDePasseAidant sur le PC. */
object MotDePasse {
    private const val TAILLE_CLE = 32
    private const val MEMOIRE_KIO = 64 * 1024
    private const val PASSES = 3
    private const val VOIES = 4

    fun deriver(motDePasse: String, sel: ByteArray): ByteArray {
        val argon2 = Argon2BytesGenerator()
        argon2.init(
            Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withSalt(sel)
                .withMemoryAsKB(MEMOIRE_KIO)
                .withIterations(PASSES)
                .withParallelism(VOIES)
                .build(),
        )
        val cle = ByteArray(TAILLE_CLE)
        argon2.generateBytes(Normalizer.normalize(motDePasse, Normalizer.Form.NFC).toByteArray(), cle)
        return cle
    }

    /** Secret de la vérification mutuelle, propre à ce code. */
    fun secret(cle: ByteArray, code: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(cle, "HmacSHA256"))
        return mac.doFinal("depano-v1|$code".toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
