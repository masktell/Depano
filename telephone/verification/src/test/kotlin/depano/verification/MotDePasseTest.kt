package depano.verification

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class MotDePasseTest {
    @Test
    fun vecteurs_communs() {
        val cle = MotDePasse.deriver(Vecteurs.texte("motDePasse"), Vecteurs.octets("sel"))
        assertContentEquals(Vecteurs.octets("cle"), cle)
        assertEquals(Vecteurs.texte("secret"), MotDePasse.secret(cle, Vecteurs.texte("code")))
    }

    @Test
    fun accent_compose_ou_decompose_donne_la_meme_cle() {
        val sel = ByteArray(16)
        assertContentEquals(
            MotDePasse.deriver("ma cl\u00E9 secr\u00E8te", sel),
            MotDePasse.deriver("ma cle\u0301 secre\u0300te", sel),
        )
    }
}
