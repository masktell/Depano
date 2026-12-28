package depano.proche

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import java.util.Locale

/**
 * Mots que le proche lit sur son téléphone. Ils changent avec la version d'Android et la marque.
 * [listeAOuvrir] : [liste] est une ligne à toucher, et non le titre au-dessus de Dépano C.
 * [blocage] : Android peut d'abord refuser l'activation. [bloqueur] : le téléphone a un « Bloqueur automatique », à
 * couper pour installer Dépano C. [sourceDansUnePage] : l'interrupteur d'une application est sur sa propre page.
 */
data class Reperes(
    val liste: String,
    val listeAOuvrir: Boolean,
    val interrupteur: String,
    val blocage: Boolean,
    val deblocage: String,
    val fiche: String,
    val bloqueur: Boolean,
    val sourceDansUnePage: Boolean,
    val source: String,
    val questionPartage: String,
    val boutonPartage: String,
)

private const val PARAMETRES = "com.android.settings"
private const val SYSTEME = "com.android.systemui"

/** [lire] donne un texte du téléphone d'après le nom de son application et le sien, ou null. Sinon, ce sont ceux d'Android en français. */
fun reperes(marque: String, version: Int, lire: (String, String) -> String? = { _, _ -> null }): Reperes {
    val samsung = marque.equals("samsung", ignoreCase = true)
    val nom = "Dépano C"
    return Reperes(
        liste = if (samsung) "Applications installées" else lire(PARAMETRES, "user_installed_services_category_title") ?: "Applications téléchargées",
        listeAOuvrir = samsung,
        interrupteur = if (samsung) "Désactivé" else "Utiliser $nom",
        // Les « paramètres restreints » existent depuis Android 13.
        blocage = version >= 33,
        deblocage = lire(PARAMETRES, "app_restricted_settings_lockscreen_title") ?: "Autoriser les paramètres restreints",
        fiche = lire(PARAMETRES, "application_info_label") ?: if (version >= 34) "Infos sur l'appli" else "Infos sur les applis",
        // Depuis One UI 6, avec Android 14.
        bloqueur = samsung && version >= 34,
        sourceDansUnePage = !samsung,
        source = lire(PARAMETRES, "external_source_switch_title") ?: if (version >= 33) "Autoriser depuis cette source" else "Autoriser cette source",
        questionPartage = (
            lire(SYSTEME, "media_projection_entry_app_permission_dialog_title") ?: lire(SYSTEME, "media_projection_dialog_title") ?: when {
                version >= 36 -> "Partager votre écran avec %s ?"
                version >= 34 -> "Commencer à enregistrer ou à caster avec %s ?"
                else -> "Démarrer l'enregistrement ou la diffusion avec %s ?"
            }
        ).replace("%1\$s", nom).replace("%s", nom),
        boutonPartage = lire(SYSTEME, "media_projection_entry_app_permission_dialog_continue_entire_screen")
            ?: lire(SYSTEME, "media_projection_entry_app_permission_dialog_continue")
            ?: lire(SYSTEME, "media_projection_action_text")
            ?: if (version >= 36) "Partager l'écran" else "Commencer",
    )
}

fun reperes(contexte: Context) = reperes(Build.MANUFACTURER, Build.VERSION.SDK_INT) { application, nom -> texteDuTelephone(contexte, application, nom) }

/** Un texte resté en anglais sur un téléphone en français n'est pas celui que le proche voit. */
private fun texteDuTelephone(contexte: Context, application: String, nom: String): String? {
    if (Locale.getDefault().language != "fr") return null
    fun lire(langue: Locale): String? = try {
        val reglage = Configuration(contexte.resources.configuration).apply { setLocale(langue) }
        val textes = contexte.createPackageContext(application, 0).createConfigurationContext(reglage).resources
        @Suppress("DiscouragedApi")
        textes.getIdentifier(nom, "string", application).takeIf { it != 0 }?.let { textes.getText(it).toString() }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
    return lire(Locale.getDefault())?.takeIf { it.isNotBlank() && it != lire(Locale.ENGLISH) }
}
