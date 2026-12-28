package depano.verification

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.params.HKDFParameters

/**
 * Messages chiffrés entre les deux appareils, reçus dans l'ordre d'envoi. Un message refusé
 * ferme le canal.
 */
class CanalChiffre(cleCommune: ByteArray, cotePc: Boolean) {
    private val envoi: SecretKeySpec
    private val reception: SecretKeySpec
    private var envoyes = 0L
    private var recus = 0L
    private var ferme = false

    init {
        val duPc = cle(cleCommune, "depano-v1 pc>aidant")
        val delAidant = cle(cleCommune, "depano-v1 aidant>pc")
        envoi = if (cotePc) duPc else delAidant
        reception = if (cotePc) delAidant else duPc
    }

    @Synchronized
    fun chiffrer(clair: ByteArray): String {
        if (ferme) throw VerificationException("Canal fermé")
        return Base64.getEncoder().encodeToString(aes(Cipher.ENCRYPT_MODE, envoi, envoyes++).doFinal(clair))
    }

    @Synchronized
    fun dechiffrer(base64: String): ByteArray {
        if (ferme) throw VerificationException("Canal fermé")
        try {
            return aes(Cipher.DECRYPT_MODE, reception, recus).doFinal(Base64.getDecoder().decode(base64))
                .also { recus++ }
        } catch (e: IllegalArgumentException) {
            refuser(e)
        } catch (e: GeneralSecurityException) {
            refuser(e)
        }
    }

    private fun refuser(cause: Exception): Nothing {
        ferme = true
        throw VerificationException("Message refusé", cause)
    }

    companion object {
        private const val TAILLE_CLE = 32
        private const val ETIQUETTE_BITS = 128
        private val CONTEXTE = "depano-v1".toByteArray()

        /** Canal neuf après une coupure. Chaque appareil fournit un aléa : la clé n'a jamais servi. */
        fun renouveler(cleCommune: ByteArray, aleaPc: ByteArray, aleaAidant: ByteArray, cotePc: Boolean) =
            CanalChiffre(deriver(cleCommune, aleaPc + aleaAidant, "depano-v1 reprise"), cotePc)

        private fun deriver(cleCommune: ByteArray, sel: ByteArray?, usage: String): ByteArray {
            val hkdf = HKDFBytesGenerator(SHA256Digest())
            hkdf.init(HKDFParameters(cleCommune, sel, usage.toByteArray()))
            return ByteArray(TAILLE_CLE).also { hkdf.generateBytes(it, 0, it.size) }
        }

        private fun cle(cleCommune: ByteArray, usage: String) = SecretKeySpec(deriver(cleCommune, null, usage), "AES")

        private fun aes(mode: Int, cle: SecretKeySpec, numero: Long): Cipher {
            val nonce = ByteBuffer.allocate(12).putInt(0).putLong(numero).array()
            return Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, cle, GCMParameterSpec(ETIQUETTE_BITS, nonce))
                updateAAD(CONTEXTE)
            }
        }
    }
}
