using System.Collections.Concurrent;
using Depano.Seance;
using System.Diagnostics;
using Depano.Windows.Tests.Video;
using Microsoft.Extensions.Time.Testing;
using Xunit.Abstractions;

namespace Depano.Distance.Tests;

/// <summary>Séance complète entre SeanceReprenable et un second pair WebRTC, sur le réseau local.</summary>
public abstract class EssaiSeance : IAsyncLifetime
{
    private protected EcranFictif Ecran = new();
    protected int TotalEcrans = 1;
    private protected readonly SortieFictive Sortie = new();
    private protected readonly CancellationTokenSource Arret = new();
    private protected readonly FakeTimeProvider Horloge = new();
    private protected readonly ConcurrentQueue<bool> Coupures = new();
    private protected TelephoneDeTest Telephone = null!;
    private protected LiaisonEnMemoire Serveur = null!;
    protected Task<FinSeance> Seance = null!;
    private protected SeanceReprenable Reprenable = null!;
    private protected Depart Depart = new();

    private protected void Demarrer(Func<string, string>? modifierReponse = null, bool relaisImpose = false, Uri? secours = null)
    {
        var (pc, telephone) = LiaisonEnMemoire.Paire(out Serveur, secours);
        Telephone = new TelephoneDeTest(telephone, modifierReponse) { SecoursImmediat = relaisImpose && secours is not null };
        // Chaque connexion ouvre sa propre capture, qui donne d'abord une image complète.
        var seance = new SeanceReprenable(pc, () => Ecran = new EcranFictif { Total = TotalEcrans }, Sortie, Horloge) { RelaisImpose = relaisImpose, Depart = Depart };
        seance.Coupure += Coupures.Enqueue;
        Reprenable = seance;
        Seance = seance.Executer(Arret.Token);
    }

    public Task InitializeAsync() => Task.CompletedTask;

    public async Task DisposeAsync()
    {
        await Arret.CancelAsync();
        await Seance.WaitAsync(TimeSpan.FromSeconds(10));
        await Telephone.DisposeAsync();
    }

    internal static (int, int) Taille(byte[] h264)
    {
        using var decodeur = new DecodeurDeTest();
        decodeur.Decoder(h264);
        return (decodeur.Largeur, decodeur.Hauteur);
    }

    internal static bool EstImageCle(byte[] h264)
    {
        for (var i = 0; i + 3 < h264.Length; i++)
            if (h264[i] == 0 && h264[i + 1] == 0 && h264[i + 2] == 1 && (h264[i + 3] & 0x1F) == 5)
                return true;
        return false;
    }
}

public class ImageTests(ITestOutputHelper sortie) : EssaiSeance
{
    [Fact]
    public async Task Image_recue()
    {
        var chrono = Stopwatch.StartNew();
        Demarrer();
        await Attente.Que(() => !Telephone.Images.IsEmpty, 5);
        sortie.WriteLine($"Première image en {chrono.ElapsedMilliseconds} ms\n{Telephone.Offre}");
        Assert.True(Telephone.Images.TryDequeue(out var image));
        using var decodeur = new DecodeurDeTest();
        Assert.NotNull(decodeur.Decoder(image));
        Assert.Equal((640, 480), (decodeur.Largeur, decodeur.Hauteur));
    }

    [Fact]
    public async Task Ecran_immobile_puis_image_cle_sur_demande()
    {
        Demarrer();
        await Attente.Que(() => !Telephone.Images.IsEmpty);
        await Task.Delay(3000);
        Telephone.Images.Clear();
        await Task.Delay(3000);
        var octets = Telephone.Images.Sum(i => i.Length);
        sortie.WriteLine($"{octets * 8 / 3} bit/s");
        Assert.True(octets * 8 / 3 < 20_000);

        Telephone.Images.Clear();
        Telephone.DemanderImageCle();
        await Attente.Que(() => Telephone.Images.Any(EstImageCle), 1);
    }

    [Fact]
    public async Task Taille_de_l_ecran_annoncee()
    {
        Demarrer();
        await Attente.Que(() => Telephone.Messages.Contains("""{"t":"ecran","l":640,"h":480,"n":1,"total":1}"""));
        Ecran.Changer(800, 600);
        await Attente.Que(() => Telephone.Messages.Contains("""{"t":"ecran","l":800,"h":600,"n":1,"total":1}"""));
        await Attente.Que(() => Telephone.Images.Where(EstImageCle).Select(Taille).Contains((800, 600)), 5);
    }
}

public class DroitsTests : EssaiSeance
{
    private string[] Recus => [.. Telephone.Messages.Where(m => m.Contains("droits"))];

    [Fact]
    public async Task Droits_annonces()
    {
        Demarrer();
        await Attente.Que(() => Recus.Length == 1);
        Reprenable.Droits = Droits.Demande;
        Reprenable.Droits = Droits.Refuse;
        await Attente.Que(() => Recus.Length == 3);
        Assert.Equal(["""{"t":"droits","e":"normal"}""", """{"t":"droits","e":"demande"}""", """{"t":"droits","e":"refuse"}"""], Recus);
    }

    [Fact]
    public async Task Droits_annonces_apres_une_reprise()
    {
        Demarrer();
        await Attente.Que(() => Recus.Length == 1);
        Reprenable.Droits = Droits.Echec;
        await Attente.Que(() => Recus.Length == 2);
        Telephone.Messages.Clear();
        await Telephone.Envoyer(new Reprendre(1));
        await Attente.Que(() => Recus.Contains("""{"t":"droits","e":"echec"}"""), 20);
    }

    [Fact]
    public async Task Attente_annoncee()
    {
        Demarrer();
        await Attente.Que(() => !Telephone.Images.IsEmpty);
        Ecran.Inaccessible = true;
        await Attente.Que(() => Telephone.Messages.Contains("""{"t":"attente","b":true}"""));
        Ecran.Inaccessible = false;
        await Attente.Que(() => Telephone.Messages.Contains("""{"t":"attente","b":false}"""));
    }

    [Fact]
    public async Task Passage_demande()
    {
        Demarrer();
        await Telephone.Agir("""{"t":"elever"}""");
        await Attente.Que(() => Sortie.Appels.Contains("elever"));
    }
}

public class ActionsTests : EssaiSeance
{
    [Fact]
    public async Task Actions_executees_dans_l_ordre()
    {
        Demarrer();
        await Telephone.Agir([.. Enumerable.Range(0, 100).Select(i => $$"""{"t":"deplacer","x":{{i}},"y":1}"""), "illisible"]);
        await Attente.Que(() => Sortie.Appels.Count >= 100);
        Assert.Equal(Enumerable.Range(0, 100).Select(i => $"deplacer {i} 1"), Sortie.Appels);
    }

    [Fact]
    public async Task Arret_pendant_un_long_texte()
    {
        Demarrer();
        await Telephone.Agir("""{"t":"touche","c":17,"bas":true}""", """{"t":"bouton","b":"gauche","bas":true}""",
            $$"""{"t":"texte","v":"{{new string('a', 1000)}}"}""", """{"t":"molette","d":120}""");
        await Attente.Que(() => Sortie.Appels.Count > 10);
        await Telephone.Terminer();
        await Task.Delay(200);
        var appels = Sortie.Appels.ToArray();
        Assert.Equal(["touche 17 haut", "bouton Gauche haut"], appels[^2..]);
        Assert.DoesNotContain("molette 120", appels);
        Assert.Equal(FinSeance.ArreteeParLeTelephone, await Seance.WaitAsync(TimeSpan.FromSeconds(5)));
        Assert.Equal(appels.Length, Sortie.Appels.Count);
    }

    [Fact]
    public async Task Arret_sur_le_pc()
    {
        Demarrer();
        await Telephone.Agir("""{"t":"touche","c":17,"bas":true}""");
        await Attente.Que(() => !Sortie.Appels.IsEmpty);
        await Arret.CancelAsync();
        Assert.Equal(FinSeance.ArreteeSurLePc, await Seance.WaitAsync(TimeSpan.FromSeconds(5)));
        Assert.Equal(["touche 17 bas", "touche 17 haut"], Sortie.Appels);
        await Attente.Que(() => Telephone.FinRecue, 2);
    }
}

public class EcransTests : EssaiSeance
{
    private const string Annonce = """{"t":"ecran","l":640,"h":480,"n":2,"total":2}""";

    private async Task Ouvrir()
    {
        TotalEcrans = 2;
        Demarrer();
        await Attente.Que(() => !Telephone.Images.IsEmpty);
    }

    [Fact]
    public async Task Changement_d_ecran()
    {
        await Ouvrir();
        await Telephone.Agir("""{"t":"touche","c":17,"bas":true}""");
        await Attente.Que(() => !Sortie.Appels.IsEmpty);
        await Task.Delay(500);
        Telephone.Images.Clear();
        await Telephone.Agir("""{"t":"choisir","n":2}""");
        await Attente.Que(() => Telephone.Messages.Contains(Annonce), 2);
        await Attente.Que(() => Telephone.Images.Any(EstImageCle), 1);
        await Telephone.Agir("""{"t":"deplacer","x":10,"y":10}""");
        await Attente.Que(() => Sortie.Appels.Count >= 3);
        Assert.Equal(["touche 17 bas", "touche 17 haut", "deplacer -630 10"], Sortie.Appels);
    }

    [Theory]
    [InlineData(0)]
    [InlineData(1)]
    [InlineData(3)]
    [InlineData(-1)]
    public async Task Choix_sans_effet(int numero)
    {
        await Ouvrir();
        await Telephone.Agir($$"""{"t":"choisir","n":{{numero}}}""", """{"t":"deplacer","x":10,"y":10}""");
        await Attente.Que(() => !Sortie.Appels.IsEmpty);
        Assert.Equal(["deplacer 10 10"], Sortie.Appels);
        Assert.DoesNotContain(Annonce, Telephone.Messages);
    }

    [Fact]
    public async Task Action_visant_l_ancien_ecran()
    {
        await Ouvrir();
        Ecran.Pret = false;
        await Telephone.Agir("""{"t":"choisir","n":2}""", """{"t":"deplacer","x":10,"y":10}""",
            """{"t":"bouton","b":"gauche","bas":true}""", """{"t":"bouton","b":"gauche","bas":false}""", """{"t":"molette","d":120}""");
        await Attente.Que(() => !Sortie.Appels.IsEmpty);
        Assert.Equal(["molette 120"], Sortie.Appels);
        Ecran.Pret = true;
        await Attente.Que(() => Telephone.Messages.Contains(Annonce), 2);
        await Telephone.Agir("""{"t":"deplacer","x":10,"y":10}""");
        await Attente.Que(() => Sortie.Appels.Contains("deplacer -630 10"));
    }

    [Fact]
    public async Task Ecran_conserve_apres_une_reprise()
    {
        await Ouvrir();
        await Telephone.Agir("""{"t":"choisir","n":2}""");
        await Attente.Que(() => Telephone.Messages.Contains(Annonce), 2);
        Telephone.Messages.Clear();
        await Telephone.Envoyer(new Depano.Seance.Reprendre(1));
        await Attente.Que(() => Telephone.Messages.Any(m => m.Contains("ecran")));
        Assert.Equal(Annonce, Telephone.Messages.First(m => m.Contains("ecran")));
    }
}

public class RefusTests : EssaiSeance
{
    [Fact]
    public async Task Empreinte_modifiee()
    {
        Demarrer(sdp => System.Text.RegularExpressions.Regex.Replace(sdp, "(a=fingerprint:sha-256 )..", "${1}00")
            .Replace("a=fingerprint:sha-256 00:00", "a=fingerprint:sha-256 00:01"));
        Assert.Equal(FinSeance.ConnexionImpossible, await Seance.WaitAsync(TimeSpan.FromSeconds(20)));
        Assert.Empty(Telephone.Images);
        Assert.Empty(Sortie.Appels);
    }
}

public class RelaisTests : EssaiSeance
{
    [Fact]
    public async Task Relais_impose()
    {
        Demarrer(relaisImpose: true);
        Assert.Equal(FinSeance.ConnexionImpossible, await Seance.WaitAsync(TimeSpan.FromSeconds(20)));
        Assert.Empty(Telephone.Images);
    }

    [Fact]
    public async Task Sans_liaison_directe_tout_passe_par_le_serveur()
    {
        using var serveur = new ServeurSecours();
        Demarrer(relaisImpose: true, secours: serveur.Adresse);
        await Attente.Que(() => !Telephone.Images.IsEmpty);
        Assert.Equal(true, Reprenable.Etat!.Relayee);
        Assert.True(EstImageCle(Telephone.Images.First()));
        await Telephone.Agir("""{"t":"deplacer","x":10,"y":20}""");
        await Attente.Que(() => !Sortie.Appels.IsEmpty);
        Assert.All(serveur.Jetons, j => Assert.Matches("^[0-9a-f]{64}$", j));

        // Une coupure brève du serveur se répare sans nouvelle connexion.
        serveur.Couper();
        await Attente.Que(() => serveur.Ouvertures == 4);
        var recues = Telephone.Images.Count;
        Ecran.Changer(320, 240);
        await Attente.Que(() => Telephone.Images.Count > recues);
        Assert.Single(Telephone.Offres);

        await Telephone.Terminer();
        Assert.Equal(FinSeance.ArreteeParLeTelephone, await Seance.WaitAsync(TimeSpan.FromSeconds(10)));
    }

    [Fact]
    public async Task Liaison_directe_sans_solliciter_le_serveur()
    {
        using var serveur = new ServeurSecours();
        Demarrer(secours: serveur.Adresse);
        await Attente.Que(() => !Telephone.Images.IsEmpty);
        await Task.Delay(5000);
        Assert.Equal(false, Reprenable.Etat!.Relayee);
        Assert.Equal(0, serveur.Ouvertures);
    }
}
