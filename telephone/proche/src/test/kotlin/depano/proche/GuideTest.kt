package depano.proche

import kotlin.test.Test
import kotlin.test.assertEquals

class GuideTest {
    @Test
    fun bloqueur_seulement_chez_samsung() = assertEquals(listOf(true, false), listOf("Samsung", "Google").map { reperes(it, 34).bloqueur })

    @Test
    fun adapte_a_la_version() {
        assertEquals(listOf(false, false, true, true), listOf(31, 32, 33, 37).map { reperes("samsung", it).blocage })
        assertEquals(listOf(false, false, true, true), listOf(31, 33, 34, 37).map { reperes("samsung", it).bloqueur })
        assertEquals(listOf("Commencer", "Commencer", "Commencer", "Partager l'écran", "Partager l'écran"), listOf(31, 34, 35, 36, 37).map { reperes("Google", it).boutonPartage })
    }

    @Test
    fun chemin_du_deblocage_adapte_au_telephone() {
        // Vérifié sous Android 14 et Android 17.
        assertEquals(listOf(true, true, true, false), listOf(33, 34, 36, 37).map { reperes("samsung", it).ficheParListe })
        assertEquals(listOf(false, false), listOf(34, 37).map { reperes("Google", it).ficheParListe })
        assertEquals(PageParametres.APPLICATIONS, reperes("samsung", 34).pageDeblocage)
        assertEquals(PageParametres.FICHE, reperes("samsung", 37).pageDeblocage)
    }

    @Test
    fun les_mots_du_telephone_passent_d_abord() =
        assertEquals("Démarrer", reperes("samsung", 33) { _, nom -> mapOf("media_projection_action_text" to "Démarrer")[nom] }.boutonPartage)

    @Test
    fun retour_des_parametres_sans_activation() = assertEquals(EtapeGuide.BILAN, EtapeGuide.ACTIVER.auRetour(active = false))

    @Test
    fun apres_le_deblocage_on_recommence_l_activation() = assertEquals(EtapeGuide.RECOMMENCER, EtapeGuide.DEBLOQUER.auRetour(active = false))

    @Test
    fun second_essai_sans_activation() = assertEquals(EtapeGuide.BILAN, EtapeGuide.RECOMMENCER.auRetour(active = false))

    @Test
    fun les_pages_de_protection_restent_affichees_au_retour() {
        for (etape in listOf(EtapeGuide.COUPER_PLAY_PROTECT, EtapeGuide.METTRE_A_JOUR, EtapeGuide.REMETTRE, EtapeGuide.REMIS)) for (active in listOf(true, false)) assertEquals(etape, etape.auRetour(active))
    }

    @Test
    fun termine_des_que_l_aide_est_activee() = listOf(EtapeGuide.ACTIVER, EtapeGuide.BILAN, EtapeGuide.DEBLOQUER, EtapeGuide.RECOMMENCER).forEach { assertEquals(EtapeGuide.TERMINE, it.auRetour(active = true)) }

    @Test
    fun avancement_du_guide() {
        assertEquals(1, EtapeGuide.ACTIVER.avancement)
        for (e in listOf(EtapeGuide.COUPER_PLAY_PROTECT, EtapeGuide.METTRE_A_JOUR, EtapeGuide.REMETTRE, EtapeGuide.REMIS)) assertEquals(null, e.avancement)
    }
}
