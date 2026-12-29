package depano.proche

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.TextView
import depano.aide.Action
import depano.aide.BoutonSysteme
import depano.aide.Champ
import depano.aide.GesteTactile
import depano.aide.Point
import depano.aide.Systeme
import depano.aide.Texte
import depano.aide.Touche
import depano.aide.Toucher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Touche l'écran et écrit pour l'aidant. N'agit que sur les actions d'une aide en cours. */
class ServiceToucher : AccessibilityService() {
    private var ecran = Taille(1, 1)
    private val toucher = Toucher({ ecran.hauteur }, ::ajouter)
    private val attente = ArrayDeque<GesteTactile>()
    private var enCours = false
    private var bandeau: View? = null
    private var place = Place()

    override fun onServiceConnected() {
        // Écrit aussi dans les mots de passe, que l'accessibilité ne sait pas relire.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            serviceInfo = serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_INPUT_METHOD_EDITOR }
        // Aussi après un redémarrage : c'est elle qui referme l'accès s'il ne sert pas.
        (application as Depano).assistance
        _actif.value = this
        // Activé pendant le guide : le proche n'a pas à retrouver son chemin.
        if (revenirApres) startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        revenirApres = false
    }

    override fun onUnbind(intent: Intent?): Boolean {
        retirerBandeau()
        _actif.value = null
        return false
    }

    override fun onAccessibilityEvent(evenement: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    fun agir(action: Action, ecran: Taille) {
        this.ecran = ecran
        when (action) {
            is Texte -> ecrire(action.valeur)
            is Touche -> if (action.bas) frapper(action.code)
            is Systeme -> performGlobalAction(
                when (action.bouton) {
                    BoutonSysteme.RETOUR -> GLOBAL_ACTION_BACK
                    BoutonSysteme.ACCUEIL -> GLOBAL_ACTION_HOME
                    BoutonSysteme.RECENTS -> GLOBAL_ACTION_RECENTS
                },
            )
            else -> toucher.recevoir(action)
        }
    }

    /** Abandonne ce qui n'est pas encore fait : la connexion est coupée. */
    fun oublier() {
        toucher.oublier()
        attente.clear()
    }

    /** Android annule un geste quand un autre commence : ils passent un par un. */
    private fun ajouter(geste: GesteTactile) {
        attente += geste
        if (!enCours) suivant()
    }

    private fun suivant() {
        val geste = attente.removeFirstOrNull()
        enCours = geste != null
        if (geste != null) jouer(geste, 0, null)
    }

    private fun jouer(geste: GesteTactile, rang: Int, precedent: GestureDescription.StrokeDescription?) {
        val trait = geste.traits.getOrNull(rang) ?: return suivant()
        val chemin = Path().apply {
            trait.points.map(::borner).forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x, y) else lineTo(x, y) }
        }
        val suite = rang < geste.traits.lastIndex
        val description = precedent?.continueStroke(chemin, 0, trait.duree, suite)
            ?: GestureDescription.StrokeDescription(chemin, 0, trait.duree, suite)
        val lance = dispatchGesture(
            GestureDescription.Builder().addStroke(description).build(),
            object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) = jouer(geste, rang + 1, description)
                override fun onCancelled(g: GestureDescription?) = suivant()
            },
            null,
        )
        if (!lance) suivant()
    }

    private fun borner(p: Point) =
        p.x.coerceIn(0, ecran.largeur - 1).toFloat() to p.y.coerceIn(0, ecran.hauteur - 1).toFloat()

    private fun ecrire(texte: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val saisie = inputMethod?.currentInputConnection
            if (saisie != null) return saisie.commitText(texte, 1, null)
        }
        modifier { it.inserer(texte) }
    }

    /** [code] est celui d'une touche de PC, le même que pour Dépano C sur Windows. */
    private fun frapper(code: Int) {
        if (code == ECHAP) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val methode = inputMethod
            val saisie = methode?.currentInputConnection
            if (saisie != null) {
                val editeur = methode.currentInputEditorInfo?.imeOptions ?: 0
                val valider = editeur and EditorInfo.IME_MASK_ACTION
                if (code == ENTREE && editeur and EditorInfo.IME_FLAG_NO_ENTER_ACTION == 0 && valider > EditorInfo.IME_ACTION_NONE) {
                    saisie.performEditorAction(valider)
                } else {
                    val touche = TOUCHES[code] ?: return
                    saisie.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, touche))
                    saisie.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, touche))
                }
                return
            }
        }
        when (code) {
            EFFACER -> modifier(Champ::effacer)
            ENTREE -> if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
                champ()?.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id) != true
            ) modifier { it.inserer("\n") }
        }
    }

    private fun champ(): AccessibilityNodeInfo? = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)

    private fun modifier(changement: (Champ) -> Champ) {
        val champ = champ() ?: return
        // Relu, un mot de passe n'est qu'une suite de points.
        if (champ.isPassword) return
        val texte = if (champ.isShowingHintText) "" else champ.text?.toString().orEmpty()
        val nouveau = changement(Champ(texte, champ.textSelectionEnd, champ.textSelectionStart))
        champ.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, nouveau.texte)
        })
        champ.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, nouveau.fin)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, nouveau.fin)
        })
    }

    /** Rappelle l'aide en cours par-dessus les autres applications, avec de quoi l'arrêter. Se déplace au doigt. */
    fun montrerBandeau(etat: Etat, arreter: () -> Unit) {
        retirerBandeau()
        if (!etat.enSeance) {
            place = Place()
            return
        }
        val points = resources.displayMetrics.density
        fun dp(valeur: Int) = (valeur * points).toInt()
        val vue = BandeauGlissant(this) { place = it }.apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(4), dp(6), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = 28 * points
                setColor(Color.rgb(0x0E, 0x17, 0x28))
                setStroke(dp(2), Color.rgb(0x6F, 0xE3, 0xA5))
            }
            addView(TextView(context).apply {
                text = "⋮⋮"
                textSize = 20f
                setTextColor(Color.rgb(0x8F, 0xA3, 0xBF))
                setPadding(0, 0, dp(8), 0)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
            addView(TextView(context).apply {
                text = if (etat == Etat.Reconnexion) "Reconnexion…" else "Aide en cours"
                textSize = 16f
                setTextColor(Color.rgb(0xDC, 0xE8, 0xF7))
                setPadding(0, 0, dp(12), 0)
            })
            addView(Button(context).apply {
                text = "Arrêter"
                isAllCaps = false
                textSize = 16f
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    cornerRadius = 22 * points
                    setColor(Color.rgb(0xB4, 0x23, 0x18))
                }
                setOnClickListener { arreter() }
            })
        }
        getSystemService(WindowManager::class.java).addView(
            vue,
            WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                x = place.x
                y = place.y
            },
        )
        bandeau = vue
    }

    private fun retirerBandeau() {
        bandeau?.let(getSystemService(WindowManager::class.java)::removeView)
        bandeau = null
    }

    companion object {
        private val _actif = MutableStateFlow<ServiceToucher?>(null)

        /** Null tant que le proche n'a pas activé Dépano C dans l'accessibilité. */
        val actif: StateFlow<ServiceToucher?> = _actif

        /** Le proche a quitté Dépano C pour l'activer dans les Paramètres. */
        var revenirApres = false

        private const val EFFACER = 8
        private const val ENTREE = 13
        private const val ECHAP = 27
        private val TOUCHES = mapOf(
            EFFACER to KeyEvent.KEYCODE_DEL, 9 to KeyEvent.KEYCODE_TAB, ENTREE to KeyEvent.KEYCODE_ENTER,
            35 to KeyEvent.KEYCODE_MOVE_END, 36 to KeyEvent.KEYCODE_MOVE_HOME, 37 to KeyEvent.KEYCODE_DPAD_LEFT, 38 to KeyEvent.KEYCODE_DPAD_UP,
            39 to KeyEvent.KEYCODE_DPAD_RIGHT, 40 to KeyEvent.KEYCODE_DPAD_DOWN, 46 to KeyEvent.KEYCODE_FORWARD_DEL,
        )
    }
}
