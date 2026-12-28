package depano.proche

import depano.aide.FinAide
import depano.verification.MotifFin

enum class MotifArret {
    PAS_DE_CONNEXION, CODE_EXPIRE, TROP_D_ERREURS, AIDANT_PARTI, SERVEUR_REFUSE, ARRETEE_ICI, REFUSEE, SANS_REPONSE,
    ARRETEE_PAR_L_AIDANT, CONNEXION_PERDUE, CONNEXION_IMPOSSIBLE, ERREUR,
}

/** Ce que voit le proche. */
sealed interface Etat {
    data object Accueil : Etat
    data object Preparation : Etat

    /** [limite] est donnée par l'horloge du téléphone, en millisecondes depuis son démarrage. */
    data class Code(val code: String, val limite: Long) : Etat

    /** L'aidant est vérifié et attend l'accord du proche. */
    data object Demande : Etat
    data object EnCours : Etat
    data object Reconnexion : Etat
    data class Fin(val motif: MotifArret) : Etat
}

val Etat.enSeance get() = this == Etat.EnCours || this == Etat.Reconnexion

/** Rien n'est en cours : l'accès à l'écran ne sert pas. */
val Etat.auRepos get() = this == Etat.Accueil || this is Etat.Fin

/** L'aide est vraiment finie. Sinon, le proche et l'aidant vont sans doute recommencer. */
val MotifArret.termineLAide get() = this == MotifArret.ARRETEE_ICI || this == MotifArret.ARRETEE_PAR_L_AIDANT || this == MotifArret.REFUSEE

fun texte(motif: MotifArret): String = when (motif) {
    MotifArret.PAS_DE_CONNEXION -> "Pas de connexion Internet. Vérifiez le Wi-Fi ou les données mobiles, puis appuyez sur Réessayer."
    MotifArret.CODE_EXPIRE -> "Ce code n'est plus valable. Appuyez sur Nouveau code, puis dictez-le à votre aidant."
    MotifArret.TROP_D_ERREURS -> "Trois essais erronés : ce code est annulé. Appuyez sur Nouveau code, puis dictez-le lentement."
    MotifArret.AIDANT_PARTI -> "Votre aidant s'est déconnecté. Appuyez sur Nouveau code pour recommencer."
    MotifArret.SERVEUR_REFUSE -> "L'adresse du serveur de l'aidant n'est pas la bonne. Demandez-lui de la vérifier dans Réglages de l'aidant."
    MotifArret.ARRETEE_ICI -> "Vous avez arrêté l'aide. Pour la reprendre, appuyez sur Nouveau code."
    MotifArret.REFUSEE -> "Vous avez refusé l'aide. Personne ne voit votre téléphone."
    MotifArret.SANS_REPONSE -> "La question est restée trop de temps sans réponse. Appuyez sur Nouveau code pour recommencer."
    MotifArret.ARRETEE_PAR_L_AIDANT -> "Votre aidant a terminé. Pour une nouvelle aide, appuyez sur Nouveau code."
    MotifArret.CONNEXION_PERDUE -> "La connexion avec votre aidant est perdue. Appuyez sur Nouveau code pour recommencer."
    MotifArret.CONNEXION_IMPOSSIBLE -> "Les deux téléphones n'arrivent pas à se relier. Appuyez sur Nouveau code pour réessayer."
    MotifArret.ERREUR -> "L'aide s'est arrêtée à cause d'un problème. Appuyez sur Nouveau code pour recommencer."
}

/** Pourquoi l'écran n'est pas partagé après la demande de l'aidant. */
fun sansPartage(aidantParti: Boolean, repondu: Boolean): MotifArret = when {
    aidantParti -> MotifArret.AIDANT_PARTI
    repondu -> MotifArret.REFUSEE
    else -> MotifArret.SANS_REPONSE
}

fun bouton(motif: MotifArret): String =
    if (motif == MotifArret.PAS_DE_CONNEXION || motif == MotifArret.SERVEUR_REFUSE) "Réessayer" else "Nouveau code"

fun motif(fin: FinAide): MotifArret = when (fin) {
    FinAide.ARRETEE_PAR_L_AIDANT -> MotifArret.ARRETEE_PAR_L_AIDANT
    FinAide.ARRETEE_ICI -> MotifArret.ARRETEE_ICI
    FinAide.CONNEXION_PERDUE -> MotifArret.CONNEXION_PERDUE
    FinAide.CONNEXION_IMPOSSIBLE -> MotifArret.CONNEXION_IMPOSSIBLE
}

fun motif(fin: MotifFin): MotifArret = when (fin) {
    MotifFin.EXPIRE -> MotifArret.CODE_EXPIRE
    MotifFin.TROP_D_ERREURS -> MotifArret.TROP_D_ERREURS
    MotifFin.SERVEUR_REFUSE -> MotifArret.SERVEUR_REFUSE
    MotifFin.SERVEUR_INJOIGNABLE -> MotifArret.PAS_DE_CONNEXION
}
