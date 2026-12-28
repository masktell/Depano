package depano.gestes

/** Reproduit sur le PC ce qui change dans un champ de texte du téléphone, corrections comprises. */
class Saisie(private val gestes: Gestes) {
    private var precedent = ""

    fun changer(texte: String) {
        if (texte == precedent) return
        var commun = precedent.commonPrefixWith(texte).length
        // Un émoji entamé est remplacé en entier.
        if (commun > 0 && precedent[commun - 1].isHighSurrogate()) commun--
        val retire = precedent.substring(commun)
        repeat(retire.codePointCount(0, retire.length)) { gestes.touche(EFFACER) }
        gestes.texte(texte.substring(commun))
        precedent = texte
    }

    /** À appeler quand le champ du téléphone est vidé, sans rien effacer sur le PC. */
    fun reprendre() {
        precedent = ""
    }

    /** Un champ déjà vide ne change pas : l'effacement est transmis directement. */
    fun effacerSiVide() {
        if (precedent.isEmpty()) gestes.touche(EFFACER)
    }

    private companion object {
        const val EFFACER = 8
    }
}
