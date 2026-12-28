using System.Text;
using Depano.Seance;

// Joue le rôle du PC : VerificationPc.exe wss://depano.<compte>.workers.dev
Console.OutputEncoding = Encoding.UTF8;
if (Console.IsInputRedirected) Console.InputEncoding = Encoding.UTF8;
if (args is not [var adresse] || !Uri.TryCreate(adresse, UriKind.Absolute, out var serveur)
    || serveur.Scheme is not ("ws" or "wss"))
{
    Console.Error.WriteLine("Utilisation : VerificationPc.exe wss://<serveur>");
    return 2;
}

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
    var attente = new AttenteAidant(await LiaisonServeur.Ouvrir(serveur, default), motDePasse, TimeProvider.System);
    await using var liaison = await attente.Attendre(
        code => Console.WriteLine($"Code : {code[..3]} {code[3..]} (valable 5 minutes)"), default);
    Console.WriteLine("Vérification réussie.");
    await liaison.Envoyer(new Offre("Bonjour du PC, ça marche à 100 % !"), default);
    MessageRecu? recu;
    do recu = await liaison.Recevoir(default); while (recu is Relais);
    Console.WriteLine(recu is Reponse r ? $"Reçu : {r.Sdp}" : "Téléphone parti.");
    await liaison.Recevoir(default); // attend le départ du téléphone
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
    return 1;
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
