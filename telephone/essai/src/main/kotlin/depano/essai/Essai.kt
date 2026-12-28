package depano.essai

import depano.verification.LiaisonAidant
import depano.verification.Offre
import depano.verification.Relais
import depano.verification.Reponse
import depano.verification.Resultat
import java.io.PrintStream
import kotlin.system.exitProcess
import kotlinx.coroutines.runBlocking

/** Joue le rôle du téléphone : essai https://depano.<compte>.workers.dev */
fun main(args: Array<String>) {
    System.setOut(PrintStream(System.out, true, "UTF-8"))
    val serveur = args.singleOrNull()?.trimEnd('/')
    if (serveur == null) {
        println("Utilisation : essai https://<serveur>")
        exitProcess(2)
    }
    print("Code : ")
    val code = readln().filter { it.isDigit() }
    exitProcess(runBlocking { rejoindre(serveur, code) })
}

private suspend fun rejoindre(serveur: String, code: String): Int {
    val aidant = LiaisonAidant()
    while (true) {
        when (val r = aidant.connecter(serveur, code, saisirMotDePasse())) {
            is Resultat.Verifiee -> {
                println("Vérification réussie.")
                r.liaison.envoyer(Reponse("Bonjour du téléphone, déjà relié !"))
                var recu = r.liaison.recevoir()
                while (recu is Relais) recu = r.liaison.recevoir()
                println("Reçu : ${(recu as? Offre)?.sdp}")
                r.liaison.terminer()
                return 0
            }
            is Resultat.MotDePasseErrone -> {
                if (r.reste == 0) {
                    println("Trois erreurs : code annulé.")
                    return 1
                }
                println("Mot de passe erroné. Encore ${r.reste} essai${if (r.reste > 1) "s" else ""}.")
            }
            Resultat.CodeInconnu -> return echec("Code inconnu, expiré ou déjà utilisé.")
            Resultat.Occupe -> return echec("Un autre téléphone utilise ce code.")
            Resultat.TropDeDemandes -> return echec("Trop de demandes. Attendez une minute.")
            Resultat.Injoignable -> return echec("Serveur ou PC injoignable.")
            Resultat.PcNonReconnu -> return echec("Ce PC n'a pas pu être vérifié.")
        }
    }
}

private fun echec(message: String): Int {
    println(message)
    return 1
}

private fun saisirMotDePasse(): String {
    print("Mot de passe d'aidant : ")
    System.out.flush()
    return System.console()?.readPassword()?.concatToString() ?: readln()
}
