package depano.proche

import kotlin.test.Test
import kotlin.test.assertEquals

class GuideTest {
    @Test
    fun mots_adaptes_a_la_marque() {
        val (samsung, autre) = reperes("Samsung", 34) to reperes("Google", 34)
        assertEquals("Applications installées" to "Désactivé", samsung.liste to samsung.interrupteur)
        assertEquals("Applications téléchargées" to "Utiliser Dépano C", autre.liste to autre.interrupteur)
        assertEquals(listOf(true, false), listOf(samsung.bloqueur, autre.bloqueur))
        assertEquals(listOf(true, false), listOf(samsung.listeAOuvrir, autre.listeAOuvrir))
    }

    @Test
    fun mots_adaptes_a_la_version() {
        assertEquals(listOf(false, false, true, true), listOf(31, 32, 33, 37).map { reperes("samsung", it).blocage })
        assertEquals(listOf(false, false, true, true), listOf(31, 33, 34, 37).map { reperes("samsung", it).bloqueur })
        assertEquals(listOf("Commencer", "Commencer", "Commencer", "Partager l'écran", "Partager l'écran"), listOf(31, 34, 35, 36, 37).map { reperes("Google", it).boutonPartage })
        assertEquals("Démarrer l'enregistrement ou la diffusion avec Dépano C ?", reperes("Google", 33).questionPartage)
        assertEquals("Partager votre écran avec Dépano C ?", reperes("Google", 36).questionPartage)
    }

    @Test
    fun les_mots_du_telephone_passent_d_abord() {
        val textes = mapOf("media_projection_action_text" to "Démarrer", "media_projection_dialog_title" to "Diffuser avec %1\$s ?")
        val mots = reperes("samsung", 33) { _, nom -> textes[nom] }
        assertEquals("Diffuser avec Dépano C ?" to "Démarrer", mots.questionPartage to mots.boutonPartage)
    }

    @Test
    fun retour_des_parametres_sans_activation() = assertEquals(EtapeGuide.BILAN, EtapeGuide.ACTIVER.auRetour(active = false))

    @Test
    fun apres_le_deblocage_on_recommence_l_activation() = assertEquals(EtapeGuide.RECOMMENCER, EtapeGuide.DEBLOQUER.auRetour(active = false))

    @Test
    fun second_essai_sans_activation() = assertEquals(EtapeGuide.BILAN, EtapeGuide.RECOMMENCER.auRetour(active = false))

    @Test
    fun remise_en_etat_pas_a_pas() {
        val (recent, ancien) = reperes("samsung", 34) to reperes("samsung", 31)
        assertEquals(EtapeGuide.REMETTRE_BLOCAGE, EtapeGuide.REMETTRE_SOURCES.apresRemise(recent))
        assertEquals(EtapeGuide.REMIS, EtapeGuide.REMETTRE_SOURCES.apresRemise(ancien))
        assertEquals(EtapeGuide.REMIS, EtapeGuide.REMETTRE_BLOCAGE.apresRemise(recent))
        // Revenir des Paramètres ne fait pas sauter une page : le proche confirme lui-même.
        assertEquals(EtapeGuide.REMETTRE_SOURCES, EtapeGuide.REMETTRE_SOURCES.auRetour(active = false))
    }

    @Test
    fun mise_a_jour_pas_a_pas() {
        val (recent, ancien) = reperes("samsung", 34) to reperes("samsung", 31)
        assertEquals(EtapeGuide.COUPER_BLOCAGE, debutMiseAJour(recent))
        assertEquals(EtapeGuide.INSTALLER, debutMiseAJour(ancien))
        assertEquals(EtapeGuide.INSTALLER, debutMiseAJour(reperes("Google", 36)))
        // Le proche garde la page sous les yeux en revenant, même si l'accès de l'aidant est encore ouvert.
        for (etape in listOf(EtapeGuide.COUPER_BLOCAGE, EtapeGuide.INSTALLER, EtapeGuide.A_JOUR)) for (active in listOf(true, false)) assertEquals(etape, etape.auRetour(active))
    }

    @Test
    fun termine_des_que_l_aide_est_activee() = listOf(EtapeGuide.ACTIVER, EtapeGuide.BILAN, EtapeGuide.DEBLOQUER, EtapeGuide.RECOMMENCER).forEach { assertEquals(EtapeGuide.TERMINE, it.auRetour(active = true)) }

    @Test
    fun avancement_du_guide() {
        val (recent, ancien) = reperes("samsung", 34) to reperes("Google", 36)
        assertEquals(listOf("Débloquer", "Installer", "Protéger") to 1, EtapeGuide.INSTALLER.avancement(recent))
        assertEquals(listOf("Installer", "Protéger") to 0, EtapeGuide.INSTALLER.avancement(ancien))
        assertEquals(ETAPES to 1, EtapeGuide.ACTIVER.avancement(recent))
        for (e in listOf(EtapeGuide.A_JOUR, EtapeGuide.REMETTRE_SOURCES, EtapeGuide.REMETTRE_BLOCAGE)) assertEquals("Protéger", e.avancement(recent)!!.let { (noms, i) -> noms[i] })
        assertEquals(null, EtapeGuide.REMIS.avancement(recent))
    }
}
