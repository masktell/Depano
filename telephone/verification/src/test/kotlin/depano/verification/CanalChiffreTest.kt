package depano.verification

import java.util.Base64
import kotlin.experimental.xor
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class CanalChiffreTest {
    private val vecteurs = Vecteurs.json.getValue("canal").jsonObject
    private val cle = Base64.getDecoder().decode(vecteurs.getValue("cleCommune").jsonPrimitive.content)
    private val pc = CanalChiffre(cle, cotePc = true)
    private val aidant = CanalChiffre(cle, cotePc = false)

    private fun liste(nom: String) = vecteurs.getValue(nom).jsonArray.map { it.jsonPrimitive.content }
    private fun refuse(action: () -> Unit) { assertFailsWith<VerificationException> { action() } }

    @Test
    fun aller_retour() {
        for (clair in listOf("Été".toByteArray(), ByteArray(0), ByteArray(10_000))) {
            assertContentEquals(clair, aidant.dechiffrer(pc.chiffrer(clair)))
            assertContentEquals(clair, pc.dechiffrer(aidant.chiffrer(clair)))
        }
    }

    @Test
    fun cle_renouvelee() {
        fun alea(nom: String) = Base64.getDecoder().decode(vecteurs.getValue(nom).jsonPrimitive.content)
        val pc = CanalChiffre.renouveler(cle, alea("aleaPc"), alea("aleaAidant"), cotePc = true)
        assertEquals(liste("renouvelePcVersAidant"), liste("clairs").map { pc.chiffrer(it.toByteArray()) })
    }

    @Test
    fun message_rejoue() {
        val message = pc.chiffrer(byteArrayOf(1))
        aidant.dechiffrer(message)
        refuse { aidant.dechiffrer(message) }
    }

    @Test
    fun message_modifie_puis_canal_ferme() {
        val premier = pc.chiffrer(byteArrayOf(1, 2, 3))
        val octets = Base64.getDecoder().decode(premier)
        octets[0] = octets[0] xor 1
        refuse { aidant.dechiffrer(Base64.getEncoder().encodeToString(octets)) }
        refuse { aidant.dechiffrer(premier) }
        refuse { aidant.chiffrer(byteArrayOf(1)) }
    }

    @Test
    fun message_saute() {
        pc.chiffrer(byteArrayOf(1))
        refuse { aidant.dechiffrer(pc.chiffrer(byteArrayOf(2))) }
    }

    @Test
    fun message_renvoye_par_le_meme_cote() = refuse { pc.dechiffrer(pc.chiffrer(byteArrayOf(1))) }

    @Test
    fun message_illisible() {
        for (message in listOf("", "AAAA", "pas du base64 !")) refuse { CanalChiffre(cle, true).dechiffrer(message) }
    }

    @Test
    fun vecteurs_du_canal() {
        val clairs = liste("clairs").map { it.toByteArray() }
        assertEquals(liste("pcVersAidant"), clairs.map(pc::chiffrer))
        assertEquals(liste("aidantVersPc"), clairs.map(aidant::chiffrer))
    }
}
