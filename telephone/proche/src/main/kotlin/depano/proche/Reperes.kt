package depano.proche

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import java.util.Locale

/**
 * Ce qui change avec la version d'Android et la marque du téléphone.
 * [blocage] : Android peut d'abord refuser l'activation. [bloqueur] : le téléphone a un « Bloqueur automatique ».
 * [ficheParListe] : la page de Dépano C n'a ses trois petits points que si elle est ouverte depuis la liste des applications.
 */
data class Reperes(
    val blocage: Boolean,
    val ficheParListe: Boolean,
    val bloqueur: Boolean,
    val boutonPartage: String,
) {
    /** Page à ouvrir pour autoriser les paramètres restreints. */
    val pageDeblocage get() = if (ficheParListe) PageParametres.APPLICATIONS else PageParametres.FICHE
}

private const val SYSTEME = "com.android.systemui"

/** [lire] donne un texte du téléphone d'après le nom de son application et le sien, ou null. Sinon, ce sont ceux d'Android en français. */
fun reperes(marque: String, version: Int, lire: (String, String) -> String? = { _, _ -> null }): Reperes {
    val samsung = marque.equals("samsung", ignoreCase = true)
    return Reperes(
        // Les « paramètres restreints » existent depuis Android 13.
        blocage = version >= 33,
        // Sous Android 17, l'ouverture directe suffit.
        ficheParListe = samsung && version < 37,
        // Depuis One UI 6, avec Android 14.
        bloqueur = samsung && version >= 34,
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
