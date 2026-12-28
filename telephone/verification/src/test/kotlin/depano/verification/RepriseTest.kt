package depano.verification

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RepriseTest {
    private var instant = 0L
    private val reprise = Reprise { instant }

    private fun etablir(numero: Int = 1) {
        assertTrue(reprise.accepter(numero))
        reprise.connectee()
    }

    @Test
    fun offres_de_plus_en_plus_recentes() {
        assertTrue(reprise.accepter(1))
        assertFalse(reprise.accepter(1))
        assertTrue(reprise.accepter(3))
        assertFalse(reprise.accepter(2))
        assertEquals(3, reprise.numero)
    }

    @Test
    fun premiere_connexion_impossible() {
        reprise.accepter(1)
        assertFalse(reprise.dejaEtablie)
        assertEquals(0, reprise.reste)
    }

    @Test
    fun soixante_secondes_depuis_le_debut_de_la_coupure() {
        etablir()
        reprise.coupee()
        instant = 20_000
        reprise.coupee()
        reprise.accepter(2)
        assertTrue(reprise.enCoupure)
        assertEquals(40_000, reprise.reste)
        instant = 70_000
        assertEquals(0, reprise.reste)
    }

    @Test
    fun compte_remis_a_zero() {
        etablir()
        reprise.coupee()
        instant = 50_000
        etablir(2)
        assertFalse(reprise.enCoupure)
        reprise.coupee()
        assertEquals(60_000, reprise.reste)
    }

    @Test
    fun ancienne_connexion() {
        etablir()
        reprise.accepter(2)
        assertFalse(reprise.estActuelle(1))
        assertTrue(reprise.estActuelle(2))
    }
}
