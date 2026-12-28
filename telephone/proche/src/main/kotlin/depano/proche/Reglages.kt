package depano.proche

import android.content.Context
import depano.verification.MotDePasseAidant
import depano.verification.lireAdresse
import java.text.Normalizer

/** Réglages de l'aidant. Le mot de passe lui-même n'est pas gardé, seulement ce qui permet de le vérifier. */
class Reglages(contexte: Context) {
    private val fichier = contexte.getSharedPreferences("aidant", Context.MODE_PRIVATE)

    val serveur: String? get() = fichier.getString(SERVEUR, null)?.let(::lireAdresse)
    val motDePasse: MotDePasseAidant? get() = fichier.getString(MOT_DE_PASSE, null)?.let(MotDePasseAidant::lire)
    val complets get() = serveur != null && motDePasse != null

    /** [motDePasse] est null s'il ne change pas. */
    fun enregistrer(serveur: String, motDePasse: MotDePasseAidant?) {
        fichier.edit().putString(SERVEUR, serveur).apply { motDePasse?.let { putString(MOT_DE_PASSE, it.ecrire()) } }.apply()
    }

    /** Protections remises depuis la dernière installation, qui a demandé de les couper. */
    var protectionsRemises: Boolean
        get() = fichier.getLong(REMISES, 0) == installation
        set(oui) = fichier.edit().putLong(REMISES, if (oui) installation else 0).apply()

    /** Retient qu'une mise à jour est en cours, pour finir le guide une fois la nouvelle version ouverte. */
    fun noterMiseAJour() = fichier.edit().putLong(MISE_A_JOUR, installation).apply()

    /** Vrai une seule fois, à la première ouverture de la version installée avec le guide. */
    fun vientDEtreMiseAJour(): Boolean {
        val avant = fichier.getLong(MISE_A_JOUR, 0)
        if (avant == 0L || avant == installation) return false
        fichier.edit().remove(MISE_A_JOUR).apply()
        return true
    }

    private val installation = contexte.packageManager.getPackageInfo(contexte.packageName, 0).lastUpdateTime

    private companion object {
        const val MISE_A_JOUR = "miseAJour"
        const val REMISES = "protectionsRemises"
        const val SERVEUR = "serveur"
        const val MOT_DE_PASSE = "motDePasse"
    }
}

const val LONGUEUR_MINIMUM = 10

/** Renvoie ce qui empêche d'enregistrer, ou null. */
fun erreurReglages(changement: Boolean, serveur: String, nouveau: String, confirmation: String, verifie: Boolean): String? = when {
    !verifie -> "Vérifiez d'abord qui est l'aidant, puis cochez la case."
    lireAdresse(serveur) == null -> "Il faut l'adresse complète du serveur. Exemple : https://depano.exemple.fr"
    changement && nouveau.isEmpty() && confirmation.isEmpty() -> null
    Normalizer.normalize(nouveau, Normalizer.Form.NFC).length < LONGUEUR_MINIMUM -> "Il faut au moins $LONGUEUR_MINIMUM caractères."
    nouveau != confirmation -> "Les deux mots de passe sont différents."
    else -> null
}
