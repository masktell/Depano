using System.Collections.Concurrent;
using Depano.Seance;

namespace Depano.Conduite.Tests;

public class ReglagesTests
{
    [Theory]
    [InlineData("https://depano.dupont.workers.dev", "https://depano.dupont.workers.dev")]
    [InlineData("  https://Depano.Dupont.workers.dev/ ", "https://depano.dupont.workers.dev")]
    [InlineData("wss://aide.exemple.fr/", "https://aide.exemple.fr")]
    [InlineData("https://exemple.fr:8443/famille/Depano/", "https://exemple.fr:8443/famille/Depano")]
    [InlineData("depano.dupont.workers.dev", "https://depano.dupont.workers.dev")]
    public void Adresse_reconnue(string saisie, string complete)
    {
        var adresse = Reglages.LireAdresse(saisie)!;
        Assert.Equal("wss", adresse.Scheme);
        Assert.Equal(complete, Reglages.EcrireAdresse(adresse));
        Assert.Equal(adresse, Reglages.LireAdresse(complete));
    }

    [Theory]
    [InlineData("")]
    [InlineData("depano")]
    [InlineData("depano dupont.workers.dev")]
    [InlineData("http://depano.dupont.workers.dev")]
    [InlineData("ws://depano.dupont.workers.dev")]
    [InlineData("https://exemple.fr/?a=1")]
    [InlineData("https://exemple.fr/#a")]
    [InlineData("https://exemple.fr:99999")]
    [InlineData("https://exemple..fr")]
    [InlineData("moi@depano.dupont.workers.dev")]
    public void Adresse_refusee(string saisie) => Assert.Null(Reglages.LireAdresse(saisie));

    [Fact]
    public async Task Sans_reglages()
    {
        var etats = new ConcurrentQueue<EtatInterface>();
        var assistance = new Assistance(() => null, _ => 0);
        assistance.Change += etats.Enqueue;
        assistance.Recevoir(new DemanderCode());
        await Attente.Que(() => etats.Any(e => e.Etape == Etape.Fin));
        Assert.Equal(MotifArret.Erreur, etats.Last().Motif);
        await assistance.Fermer();
    }
}

public sealed class CoffreTests : IDisposable
{
    private readonly string _dossier = Path.Combine(Path.GetTempPath(), $"DepanoTest{Guid.NewGuid():N}");
    private static readonly Uri Serveur = new("wss://depano.test:8443/famille");
    private Coffre Coffre => new(Path.Combine(_dossier, "Depano", "aidant.json"));

    public void Dispose()
    {
        if (Directory.Exists(_dossier)) Directory.Delete(_dossier, recursive: true);
    }

    private static bool Ouvre(Reglages? garde, string motDePasse) =>
        garde is { MotDePasse: var g } && MotDePasseAidant.Deriver(motDePasse, g.Sel).SequenceEqual(g.Cle);

    [Fact]
    public void Premiere_utilisation()
    {
        Assert.Null(Coffre.Lire());
        Assert.Equal(ResultatMotDePasse.Enregistre, Coffre.Definir(Serveur, null, "correct cheval pile"));
        Assert.True(Ouvre(Coffre.Lire(), "correct cheval pile"));
        Assert.Equal(Serveur, Coffre.Lire()!.Serveur);
        var fichier = Assert.Single(Directory.GetFiles(_dossier, "*", SearchOption.AllDirectories));
        Assert.DoesNotContain("cheval", File.ReadAllText(fichier));
    }

    [Fact]
    public void Changement_avec_l_ancien_seulement()
    {
        Coffre.Definir(Serveur, null, "correct cheval pile");
        Assert.Equal(ResultatMotDePasse.AncienErrone, Coffre.Definir(Serveur, null, "faux depanneur"));
        Assert.Equal(ResultatMotDePasse.AncienErrone, Coffre.Definir(Serveur, "je ne sais pas", "faux depanneur"));
        Assert.True(Ouvre(Coffre.Lire(), "correct cheval pile"));
        Assert.Equal(ResultatMotDePasse.Enregistre, Coffre.Definir(Serveur, "correct cheval pile", "agrafe batterie"));
        Assert.True(Ouvre(Coffre.Lire(), "agrafe batterie"));
    }

    [Fact]
    public void Nouvelle_adresse_seule()
    {
        var autre = new Uri("wss://autre.test");
        Coffre.Definir(Serveur, null, "correct cheval pile");
        Assert.Equal(ResultatMotDePasse.AncienErrone, Coffre.Definir(autre, "je ne sais pas", null));
        Assert.Equal(Serveur, Coffre.Lire()!.Serveur);
        Assert.Equal(ResultatMotDePasse.Enregistre, Coffre.Definir(autre, "correct cheval pile", null));
        Assert.Equal(autre, Coffre.Lire()!.Serveur);
        Assert.True(Ouvre(Coffre.Lire(), "correct cheval pile"));
    }

    [Theory]
    [InlineData("")]
    [InlineData("""{"sel":"AAAA","derivee":"AAAA"}""")]
    [InlineData("""{"sel":"AAAAAAAAAAAAAAAAAAAAAA==","derivee":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="}""")]
    public void Fichier_abime(string contenu)
    {
        Directory.CreateDirectory(Path.Combine(_dossier, "Depano"));
        File.WriteAllText(Path.Combine(_dossier, "Depano", "aidant.json"), contenu);
        Assert.Null(Coffre.Lire());
        Assert.Equal(ResultatMotDePasse.Enregistre, Coffre.Definir(Serveur, null, "correct cheval pile"));
    }

    [Fact]
    public void Ecriture_impossible()
    {
        Directory.CreateDirectory(Path.Combine(_dossier, "Depano", "aidant.json"));
        Assert.Equal(ResultatMotDePasse.EcritureImpossible, Coffre.Definir(Serveur, null, "correct cheval pile"));
    }
}
