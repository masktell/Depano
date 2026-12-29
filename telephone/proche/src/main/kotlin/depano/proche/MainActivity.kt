package depano.proche

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import depano.commun.ThemeDepano

class MainActivity : ComponentActivity() {
    private val assistance get() = (application as Depano).assistance

    private val partage = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { reponse ->
        // Sans autorisation d'Android, la question reste affichée.
        reponse.data?.takeIf { reponse.resultCode == Activity.RESULT_OK }?.let(assistance::accepter)
    }

    override fun onResume() {
        super.onResume()
        stopService(Intent(this, ServiceVeille::class.java))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(AndroidColor.TRANSPARENT), SystemBarStyle.dark(AndroidColor.TRANSPARENT))
        // Le temps de dicter le code et de répondre, le téléphone ne s'endort pas.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            ThemeDepano {
                Surface {
                    val etat by assistance.etat.collectAsState()
                    val tactile by ServiceToucher.actif.collectAsState()
                    val miseAJour by assistance.miseAJour.collectAsState()
                    var reglages by rememberSaveable { mutableStateOf(!assistance.reglages.complets) }
                    LaunchedEffect(reglages) { if (reglages) assistance.arreter() }
                    var guide by rememberSaveable { mutableStateOf<EtapeGuide?>(null) }
                    var parti by rememberSaveable { mutableStateOf(false) }
                    LaunchedEffect(Unit) { if (assistance.reglages.vientDEtreMiseAJour()) guide = EtapeGuide.REMETTRE }
                    LifecycleResumeEffect(Unit) {
                        if (parti) guide = guide?.auRetour(ServiceToucher.actif.value != null)
                        parti = false
                        onPauseOrDispose {}
                    }
                    LaunchedEffect(tactile) { if (tactile != null) guide = guide?.auRetour(active = true) }
                    val etape = guide
                    val mots = remember { reperes(this) }
                    var protectionsRemises by remember { mutableStateOf(assistance.reglages.protectionsRemises) }
                    fun changer(vers: EtapeGuide?) {
                        guide = vers
                        if (vers == EtapeGuide.REMIS) {
                            assistance.reglages.protectionsRemises = true
                            protectionsRemises = true
                        }
                    }
                    if (reglages) EcranReglages(assistance.reglages) { reglages = false }
                    else if (etape != null && etat != Etat.Demande) EcranGuide(
                        etape, mots, ::changer,
                        continuer = {
                            guide = null
                            assistance.demanderCode()
                        },
                        telecharger = {
                            miseAJour?.let {
                                assistance.reglages.noterMiseAJour()
                                // Sans navigateur, rien ne s'ouvre.
                                try {
                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it.adresse)))
                                } catch (_: ActivityNotFoundException) {
                                }
                            }
                        },
                        ouvrir = { page ->
                            parti = true
                            ServiceToucher.revenirApres = page == PageParametres.ACCESSIBILITE
                            startForegroundService(Intent(this, ServiceVeille::class.java))
                            ouvrirParametres(page)
                        },
                    )
                    else EcranPrincipal(
                        etat, tactile != null, miseAJour, protectionsRemises, mots,
                        Commandes(
                            code = { if (tactile == null) guide = EtapeGuide.ACTIVER else assistance.demanderCode() }, accepter = ::demanderPartage, refuser = assistance::refuser,
                            arreter = assistance::arreter, reglages = { reglages = true },
                            preparer = { guide = EtapeGuide.ACTIVER },
                            mettreAJour = { guide = EtapeGuide.COUPER_PLAY_PROTECT },
                            remettre = {
                                ServiceToucher.actif.value?.disableSelf()
                                guide = EtapeGuide.REMETTRE
                            },
                        ),
                    )
                }
            }
        }
    }

    private fun parametres(page: PageParametres): Intent {
        val application = Uri.parse("package:$packageName")
        return when (page) {
            PageParametres.ACCESSIBILITE -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            PageParametres.FICHE -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, application)
            PageParametres.APPLICATIONS -> Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)
            PageParametres.SOURCES -> Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
            PageParametres.BLOQUEUR -> Intent().setClassName("com.samsung.android.rampart", "com.samsung.android.rampart.ui.PhoneMainSettingAliasActivity")
            PageParametres.PLAY_PROTECT -> Intent("com.google.android.gms.settings.VERIFY_APPS_SETTINGS")
        }
    }

    private fun ouvrirParametres(page: PageParametres) = try {
        startActivity(parametres(page))
    } catch (_: ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
    } catch (_: SecurityException) {
        startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
    }

    private fun demanderPartage() {
        val partages = getSystemService(MediaProjectionManager::class.java)
        partage.launch(
            // Tout l'écran, et non une seule application.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                partages.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            else partages.createScreenCaptureIntent(),
        )
    }
}
