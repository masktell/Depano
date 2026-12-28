package depano.application

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import depano.verification.Installation
import depano.verification.LiaisonAidant
import depano.verification.MiseAJour
import depano.verification.Resultat
import depano.verification.ServeurAidant
import depano.verification.chercherMiseAJour
import depano.verification.lireAdresse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SeanceViewModel(application: Application) : AndroidViewModel(application) {
    private val aidant = LiaisonAidant()
    private val reglages = application.getSharedPreferences("reglages", Context.MODE_PRIVATE)
    private var absence: Job? = null

    /** Vide tant que l'aidant n'a pas donné l'adresse de son serveur. */
    var serveur by mutableStateOf(lireAdresse(reglages.getString(SERVEUR, null).orEmpty()).orEmpty())
        private set
    /** Vrai quand le smartphone de la salle est tenu en main. */
    var telephone by mutableStateOf(false)
    /** Version plus récente à proposer. */
    var miseAJour by mutableStateOf<MiseAJour?>(null)
        private set
    var installation by mutableStateOf(false)
        private set
    var messageServeur by mutableStateOf<String?>(null)
        private set
    var seance by mutableStateOf<SeanceTelephone?>(null)
        private set
    var enCours by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch {
            val version = application.packageManager.getPackageInfo(application.packageName, 0).versionName
            miseAJour = version?.let { chercherMiseAJour(it) }
        }
    }

    fun connecter(code: String, motDePasse: String) {
        if (enCours) return
        enCours = true
        message = null
        viewModelScope.launch {
            try {
                val resultat = aidant.connecter(serveur, code, motDePasse)
                if (resultat is Resultat.Verifiee) suivre(SeanceTelephone(getApplication(), resultat.liaison))
                else message = messagePour(resultat)
            } finally {
                enCours = false
            }
        }
    }

    fun changerServeur(adresse: String) {
        serveur = adresse
        messageServeur = null
        reglages.edit().putString(SERVEUR, adresse).apply()
    }

    fun installerServeur(jeton: String) {
        if (installation) return
        installation = true
        messageServeur = null
        viewModelScope.launch {
            try {
                val programme = withContext(Dispatchers.IO) {
                    getApplication<Application>().assets.open("serveur.js").bufferedReader().use { it.readText() }
                }
                val resultat = ServeurAidant().installer(jeton, programme)
                if (resultat is Installation.Faite) changerServeur(resultat.adresse)
                messageServeur = messagePour(resultat)
            } finally {
                installation = false
            }
        }
    }

    /** En arrière-plan, la séance ne reste pas ouverte à l'insu de l'aidant. */
    fun masquer() {
        absence = viewModelScope.launch {
            delay(ABSENCE_MAXIMUM_MS)
            seance?.arreter()
        }
    }

    fun montrer() {
        absence?.cancel()
    }

    override fun onCleared() {
        aidant.fermer()
        seance?.arreter()
    }

    private fun suivre(nouvelle: SeanceTelephone) {
        seance = nouvelle
        viewModelScope.launch {
            nouvelle.etat.collect { etat ->
                if (etat is EtatSeance.Finie) {
                    seance = null
                    message = messagePour(etat.fin, nouvelle.telephone.value == true)
                }
            }
        }
    }

    private companion object {
        const val SERVEUR = "serveur"
        const val ABSENCE_MAXIMUM_MS = 30_000L
    }
}

fun messagePour(resultat: Resultat): String? = when (resultat) {
    is Resultat.Verifiee -> null
    is Resultat.MotDePasseErrone -> when (resultat.reste) {
        0 -> CODE_PERIME
        1 -> "Mot de passe erroné. Encore 1 essai."
        else -> "Mot de passe erroné. Encore ${resultat.reste} essais."
    }
    Resultat.CodeInconnu -> CODE_PERIME
    Resultat.Occupe -> "Un autre téléphone utilise ce code."
    Resultat.TropDeDemandes -> "Trop d'essais. Attendez une minute."
    Resultat.Injoignable -> "Connexion impossible. Vérifiez votre réseau."
    Resultat.PcNonReconnu -> "Cet appareil n'a pas pu être vérifié. N'allez pas plus loin."
}

fun messagePour(fin: FinSeance, telephone: Boolean = false): String = when (fin) {
    FinSeance.ARRETEE_ICI -> "Séance terminée."
    FinSeance.ARRETEE_PAR_LE_PC -> "La séance a été arrêtée sur le ${if (telephone) "téléphone aidé" else "PC"}."
    FinSeance.REFUSEE -> "La prise en main a été refusée sur le ${if (telephone) "téléphone aidé" else "PC"}."
    FinSeance.CONNEXION_PERDUE -> "Connexion perdue. Demandez un nouveau code."
    FinSeance.CONNEXION_IMPOSSIBLE -> "Les deux appareils n'ont pas pu se joindre. Essayez depuis un autre réseau."
}

private const val CODE_PERIME = "Ce code n'est plus valable. Demandez un nouveau code."
