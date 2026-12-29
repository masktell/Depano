package depano.proche

import android.app.UiAutomation
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Active Dépano C dans l'accessibilité le temps de l'essai, puis remet le réglage d'avant. */
class BandeauTest {
    private val outils = InstrumentationRegistry.getInstrumentation()
    private val robot = outils.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    private var arrets = 0
    private var avant = ""

    private fun commande(texte: String) = ParcelFileDescriptor.AutoCloseInputStream(robot.executeShellCommand(texte)).bufferedReader().use { it.readText().trim() }

    @Before fun ouvrir() {
        robot.serviceInfo = robot.serviceInfo.apply { flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        // Android a coupé le service en lançant l'essai : il ne le relance que si le réglage change.
        avant = commande("settings get secure $REGLAGE")
        commande("settings delete secure $REGLAGE")
        commande("settings put secure $REGLAGE depano.proche/depano.proche.ServiceToucher")
        commande("settings put secure accessibility_enabled 1")
        val fin = SystemClock.uptimeMillis() + 10000
        while (ServiceToucher.actif.value == null && SystemClock.uptimeMillis() < fin) SystemClock.sleep(100)
        assertNotNull("service d'accessibilité inactif", ServiceToucher.actif.value)
        montrer(Etat.EnCours)
    }

    @After fun fermer() {
        montrer(Etat.Accueil)
        commande(if (avant == "null") "settings delete secure $REGLAGE" else "settings put secure $REGLAGE $avant")
    }

    private fun montrer(etat: Etat) {
        outils.runOnMainSync { ServiceToucher.actif.value?.montrerBandeau(etat) { arrets++ } }
        SystemClock.sleep(600)
    }

    private fun lieu(texte: String): Rect {
        val fin = SystemClock.uptimeMillis() + 10000
        while (SystemClock.uptimeMillis() < fin) {
            robot.windows.firstNotNullOfOrNull { f -> f.root?.findAccessibilityNodeInfosByText(texte)?.firstOrNull { it.packageName == outils.targetContext.packageName } }
                ?.let { n: AccessibilityNodeInfo -> return Rect().also(n::getBoundsInScreen) }
            SystemClock.sleep(100)
        }
        error("« $texte » introuvable")
    }

    private fun glisser(de: Rect, dx: Int, dy: Int) {
        val debut = SystemClock.uptimeMillis()
        fun envoyer(action: Int, part: Float) = MotionEvent.obtain(debut, SystemClock.uptimeMillis(), action, de.exactCenterX() + dx * part, de.exactCenterY() + dy * part, 0)
            .apply { source = InputDevice.SOURCE_TOUCHSCREEN }.let { robot.injectInputEvent(it, true) }
        envoyer(MotionEvent.ACTION_DOWN, 0f)
        for (i in 1..20) { envoyer(MotionEvent.ACTION_MOVE, i / 20f); SystemClock.sleep(10) }
        envoyer(MotionEvent.ACTION_UP, 1f)
        SystemClock.sleep(500)
    }

    @Test fun suitLeDoigtDepuisLeTexte() {
        val avant = lieu("Aide en cours")
        glisser(avant, 0, 900)
        assertEquals(900f, (lieu("Aide en cours").top - avant.top).toFloat(), 4f)
        assertEquals(0, arrets)
    }

    @Test fun suitLeDoigtDepuisLeBoutonSansArreter() {
        val avant = lieu("Arrêter")
        glisser(avant, -60, 700)
        val apres = lieu("Arrêter")
        assertEquals(700f, (apres.top - avant.top).toFloat(), 4f)
        assertEquals(-60f, (apres.left - avant.left).toFloat(), 4f)
        assertEquals(0, arrets)
    }

    @Test fun unAppuiArreteEncoreApresDeplacement() {
        glisser(lieu("Aide en cours"), 0, 800)
        glisser(lieu("Arrêter"), 0, 0)
        assertEquals(1, arrets)
    }

    @Test fun resteEnPlacePendantUneReconnexion() {
        glisser(lieu("Aide en cours"), 0, 800)
        val avant = lieu("Arrêter").top
        montrer(Etat.Reconnexion)
        assertEquals(avant, lieu("Arrêter").top)
    }

    @Test fun neSortPasDeLEcran() {
        glisser(lieu("Aide en cours"), 0, 5000)
        val ecran = outils.targetContext.resources.displayMetrics.heightPixels
        val bas = lieu("Arrêter")
        assertTrue("$bas pour $ecran", bas.height() > 0 && bas.bottom <= ecran && bas.top > ecran / 2)
        glisser(bas, 0, -400)
        assertEquals(-400f, (lieu("Arrêter").top - bas.top).toFloat(), 4f)
    }

    private companion object {
        const val REGLAGE = "enabled_accessibility_services"
    }
}
