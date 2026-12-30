using Depano.Commun;
using System.Text;
using Depano.Conduite;
using Depano.Distance;
using Depano.Seance;
using Depano.Windows.Capture;
using Depano.Windows.Entrees;

// Séance complète depuis la session de l'utilisateur : SeancePc.exe wss://<serveur> [relais]
if (args is ["agent", var canal, var parent]) return await Agent.Executer(canal, int.Parse(parent));

Console.OutputEncoding = Encoding.UTF8;
if (Console.IsInputRedirected) Console.InputEncoding = Encoding.UTF8;
if (args is not [var adresse, .. var options] || !Uri.TryCreate(adresse, UriKind.Absolute, out var serveur)
    || serveur.Scheme is not ("ws" or "wss") || options is not ([] or ["relais"]))
{
    Console.Error.WriteLine("Utilisation : SeancePc.exe wss://<serveur> [relais]");
    return 2;
}

var dossier = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Depano");
using var journal = new Journal(Path.Combine(dossier, "essai.log"));
SIPSorcery.LogFactory.Set(journal);
MotDePasseAidant motDePasse;
try
{
    motDePasse = MotDePasseAidant.Creer(Saisir("Mot de passe d'aidant : "));
}
catch (ArgumentException)
{
    Console.Error.WriteLine($"Le mot de passe doit avoir au moins {MotDePasseAidant.LongueurMinimum} caractères.");
    return 2;
}

try
{
    var attente = new AttenteAidant(await LiaisonServeur.Ouvrir(serveur, default), motDePasse, TimeProvider.System,
        (code, billet, arretRetour) => LiaisonServeur.Rejoindre(serveur, code, billet, arretRetour), serveur);
    await using var liaison = new LiaisonTamponnee(await attente.Attendre(
        code => Console.WriteLine($"Code : {code[..3]} {code[3..]} (valable 5 minutes)"), default));

    Console.Write("Téléphone vérifié. Autoriser la prise en main ? (o/n) ");
    if (Console.ReadLine()?.Trim().ToLowerInvariant() is not ("o" or "oui"))
    {
        await liaison.Envoyer(new Fin(), default);
        Console.WriteLine("Refusé.");
        return 1;
    }

    Conducteur? conducteur = null;
    conducteur = new Conducteur(new Passage(), (l, depart) => new SeanceReprenable(l, () => new CaptureEcran(),
        new SortieWindows(() => _ = conducteur!.Elever(0)), TimeProvider.System)
    {
        RelaisImpose = options is ["relais"], Depart = depart,
    }, () => { }, Environment.IsPrivilegedProcess ? Droits.Admin : Droits.Normal);
    conducteur.DroitsChanges += droits => journal.Afficher($"Droits : {droits}");
    conducteur.Coupure += coupee => journal.Afficher(coupee ? "Coupure, reconnexion…" : "Séance rétablie.");
    using var arret = new CancellationTokenSource();
    var execution = conducteur.Executer(liaison, arret.Token);
    journal.Afficher("Séance en cours. Entrée : arrêter. a puis Entrée : passer en administrateur, 5 secondes plus tard.");
    _ = Task.Run(async () =>
    {
        while (Console.ReadLine() is { } saisie)
        {
            if (saisie != "a")
            {
                arret.Cancel();
                return;
            }
            // Le temps de passer dans un autre programme, comme pendant un vrai dépannage.
            await Task.Delay(5000);
            _ = conducteur.Elever(0);
        }
    });

    var affiche = "";
    while (await Task.WhenAny(execution, Task.Delay(2000)) != execution)
    {
        if (conducteur.Droits == Droits.Admin && !Environment.IsPrivilegedProcess) continue;
        if (conducteur.Seance?.Etat is not { } e) continue;
        var trajet = e.Relayee switch { null => "connexion…", true => "relais", false => "directe" };
        var ligne = $"{trajet} | {e.Encodeur} | {e.Debit / 1000} kbit/s | {e.ImagesParSeconde} images/s | échelle {e.Echelle}";
        if (ligne != affiche) journal.Afficher(affiche = ligne);
    }
    journal.Afficher(await execution switch
    {
        FinSeance.ArreteeParLeTelephone => "Séance arrêtée par le téléphone.",
        FinSeance.ArreteeSurLePc => "Séance arrêtée.",
        FinSeance.ConnexionPerdue => "Connexion perdue.",
        _ => "Connexion impossible.",
    });
    AttendreFermeture();
    return 0;
}
catch (FinDuCodeException e)
{
    Console.WriteLine(e.Motif switch
    {
        MotifFin.Expire => "Code expiré.",
        MotifFin.TropDErreurs => "Trois erreurs : code annulé.",
        MotifFin.ServeurRefuse => "Ce n'est pas un serveur de Dépano.",
        _ => "Serveur injoignable.",
    });
    AttendreFermeture();
    return 1;
}
catch (Exception e)
{
    journal.Afficher($"Erreur : {e}");
    AttendreFermeture();
    return 1;
}

static void AttendreFermeture()
{
    if (Console.IsInputRedirected) return;
    Console.WriteLine("Vous pouvez fermer cette fenêtre.");
    Thread.Sleep(Timeout.Infinite);
}

static string Saisir(string question)
{
    Console.Write(question);
    if (Console.IsInputRedirected) return Console.ReadLine() ?? "";
    var saisie = new StringBuilder();
    while (Console.ReadKey(intercept: true) is { Key: not ConsoleKey.Enter } touche)
    {
        if (touche.Key == ConsoleKey.Backspace) saisie.Length = Math.Max(0, saisie.Length - 1);
        else if (!char.IsControl(touche.KeyChar)) saisie.Append(touche.KeyChar);
    }
    Console.WriteLine();
    return saisie.ToString();
}
