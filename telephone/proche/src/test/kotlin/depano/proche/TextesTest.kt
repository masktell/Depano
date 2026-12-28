package depano.proche

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TextesTest {
    private fun erreur(changement: Boolean = false, serveur: String = "https://depano.exemple.fr", nouveau: String = "dix lettres", confirmation: String = nouveau, verifie: Boolean = true) =
        erreurReglages(changement, serveur, nouveau, confirmation, verifie)

    @Test
    fun reglages_acceptes_et_refuses() {
        assertNull(erreur())
        assertNull(erreur(changement = true, nouveau = ""))
        assertTrue("cochez" in erreur(verifie = false)!!)
        assertTrue("adresse" in erreur(serveur = "http://depano")!!)
        assertTrue("10 caractères" in erreur(nouveau = "court")!!)
        assertTrue("10 caractères" in erreur(nouveau = "")!!)
        // Un accent écrit en deux signes ne compte que pour un.
        assertTrue("10 caractères" in erreur(nouveau = "e\u0301".repeat(9))!!)
        assertTrue("différents" in erreur(confirmation = "dix lettreS")!!)
    }

    @Test
    fun decompte_en_minutes_puis_en_secondes() {
        assertEquals("Encore valable 4 min 05", decompte(245))
        assertEquals("Encore valable 59 s", decompte(59))
    }

    @Test
    fun acces_coupe_des_que_l_aide_est_finie() {
        assertEquals(setOf(MotifArret.ARRETEE_ICI, MotifArret.ARRETEE_PAR_L_AIDANT, MotifArret.REFUSEE), MotifArret.entries.filter { it.termineLAide }.toSet())
    }

    @Test
    fun demande_restee_sans_reponse() {
        assertEquals(MotifArret.SANS_REPONSE, sansPartage(aidantParti = false, repondu = false))
        assertEquals(MotifArret.REFUSEE, sansPartage(aidantParti = false, repondu = true))
        assertEquals(MotifArret.AIDANT_PARTI, sansPartage(aidantParti = true, repondu = false))
        assertTrue("trop de temps" in texte(MotifArret.SANS_REPONSE))
    }

    @Test
    fun acces_garde_seulement_pendant_une_aide() {
        assertTrue(listOf(Etat.Accueil, Etat.Fin(MotifArret.CONNEXION_PERDUE)).all { it.auRepos })
        assertTrue(listOf(Etat.Preparation, Etat.Code("482915", 0), Etat.Demande, Etat.EnCours, Etat.Reconnexion).none { it.auRepos })
    }

    @Test
    fun image_reduite_sans_deformer() {
        assertEquals(Taille(886, 1920), reduire(Taille(1080, 2340), 1920))
        assertEquals(Taille(1920, 886), reduire(Taille(2340, 1080), 1920))
        assertEquals(Taille(720, 1600), reduire(Taille(721, 1600), 1920))
    }

    @Test
    fun accord_bloque_le_temps_de_lire() {
        assertEquals("Oui, accepter (5)", boutonAccepter(5))
        assertEquals("Oui, accepter", boutonAccepter(0))
    }

    @Test
    fun avancement_visible_avant_l_aide() {
        assertEquals(listOf(0, 1, 1, 2, null, null), listOf(Etat.Accueil, Etat.Preparation, Etat.Code("482915", 0), Etat.Demande, Etat.EnCours, Etat.Fin(MotifArret.REFUSEE)).map { it.avancement })
    }
}
