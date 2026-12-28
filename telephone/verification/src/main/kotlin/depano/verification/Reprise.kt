package depano.verification

/** Suit les connexions successives d'une séance et le temps qui reste pour la rétablir. */
class Reprise(private val horloge: () -> Long) {
    private var debut: Long? = null

    /** Connexion en cours, telle que le PC la numérote. */
    var numero = 0
        private set
    var dejaEtablie = false
        private set

    val enCoupure get() = debut != null

    /** Millisecondes restantes. Une première connexion manquée n'est pas reprise. */
    val reste: Long
        get() = if (!dejaEtablie) 0 else (DUREE_MS - (debut?.let { horloge() - it } ?: 0)).coerceAtLeast(0)

    /** Renvoie false pour une offre déjà vue ou plus ancienne. */
    fun accepter(numero: Int): Boolean {
        if (numero <= this.numero) return false
        this.numero = numero
        return true
    }

    fun estActuelle(numero: Int) = numero == this.numero

    fun connectee() {
        dejaEtablie = true
        debut = null
    }

    fun coupee() {
        if (debut == null) debut = horloge()
    }

    private companion object {
        const val DUREE_MS = 60_000L
    }
}
