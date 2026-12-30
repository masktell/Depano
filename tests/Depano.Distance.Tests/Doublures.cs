using Depano.Commun;
using System.Collections.Concurrent;
using System.Threading.Channels;
using Depano.Seance;
using Depano.Windows.Capture;
using Depano.Windows.Entrees;

namespace Depano.Distance.Tests;

/// <summary>Remplace le serveur entre deux appareils déjà vérifiés.</summary>
internal sealed class LiaisonEnMemoire : ILiaison
{
    private readonly Channel<string> _recus = Channel.CreateUnbounded<string>();
    private LiaisonEnMemoire _autre = null!;

    public int DemandesDeRelais { get; private set; }

    /// <summary>Le serveur annonce la même chose aux deux appareils.</summary>
    public void Annoncer(string message)
    {
        _recus.Writer.TryWrite(message);
        _autre._recus.Writer.TryWrite(message);
    }

    public static (LiaisonReprenable Pc, LiaisonReprenable Telephone) Paire() => Paire(out _);

    private const string AnnonceRelais = """{"t":"relais","iceServers":[],"secours":"0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"}""";

    /// <summary><paramref name="secours"/> est l'adresse d'un <see cref="ServeurSecours"/>.</summary>
    public static (LiaisonReprenable Pc, LiaisonReprenable Telephone) Paire(out LiaisonEnMemoire serveur, Uri? secours = null)
    {
        var cle = Enumerable.Range(0, 32).Select(i => (byte)i).ToArray();
        var (pc, telephone) = (new LiaisonEnMemoire(), new LiaisonEnMemoire());
        (pc._autre, telephone._autre) = (telephone, pc);
        serveur = pc;
        foreach (var l in new[] { pc, telephone }) l._recus.Writer.TryWrite(AnnonceRelais);
        return (new LiaisonReprenable(pc, cle, cotePc: true, secours: secours is null ? null : new Uri(secours, "pc")),
            new LiaisonReprenable(telephone, cle, cotePc: false, secours: secours is null ? null : new Uri(secours, "aidant")));
    }

    public Task Envoyer(string message, CancellationToken arret)
    {
        if (message == """{"t":"relais"}""")
        {
            DemandesDeRelais++;
            Annoncer(AnnonceRelais);
        }
        else _autre._recus.Writer.TryWrite(message);
        return Task.CompletedTask;
    }

    public async Task<string?> Recevoir(CancellationToken arret) =>
        await _recus.Reader.WaitToReadAsync(arret) ? await _recus.Reader.ReadAsync(arret) : null;

    public ValueTask DisposeAsync()
    {
        _recus.Writer.TryComplete();
        _autre._recus.Writer.TryComplete();
        return ValueTask.CompletedTask;
    }
}

/// <summary>Écran immobile, sauf quand le test le change.</summary>
internal sealed class EcranFictif : ICaptureEcran
{
    private ImageEcran? _aDonner;

    public EcranFictif(int largeur = 640, int hauteur = 480) => Changer(largeur, hauteur);

    public Zone Zone { get; private set; }
    public int Numero { get; private set; } = 1;
    public int Total { get; set; } = 1;

    /// <summary>Faux tant que le test retarde le changement d'écran.</summary>
    public volatile bool Pret = true;
    /// <summary>Vrai quand Windows cache l'écran, par exemple pendant une question administrateur.</summary>
    public volatile bool Inaccessible;
    private volatile int _choix = 1;

    /// <summary>Les écrans ont la même taille, côte à côte, le principal à droite.</summary>
    public void Choisir(int numero) => _choix = numero;

    private void Suivre()
    {
        if (!Pret || _choix == Numero) return;
        Numero = _choix;
        Changer(Zone.Largeur, Zone.Hauteur);
        Zone = Zone with { X = (1 - Numero) * Zone.Largeur };
    }

    public void Changer(int largeur, int hauteur)
    {
        var bgra = new byte[largeur * hauteur * 4];
        for (var i = 0; i < bgra.Length; i++) bgra[i] = (byte)(i / 4 % largeur * 255 / largeur);
        Zone = new Zone(0, 0, largeur, hauteur);
        Volatile.Write(ref _aDonner, new ImageEcran(bgra, largeur, hauteur));
    }

    public ImageEcran? Capturer(int attenteMs)
    {
        if (Inaccessible) throw new System.ComponentModel.Win32Exception(5);
        Suivre();
        if (Interlocked.Exchange(ref _aDonner, null) is { } image) return image;
        Thread.Sleep(attenteMs);
        return null;
    }

    public void Dispose() { }
}

internal sealed class SortieFictive : ISortie
{
    public ConcurrentQueue<string> Appels { get; } = new();
    private static string Sens(bool bas) => bas ? "bas" : "haut";
    public void Deplacer(int x, int y) => Appels.Enqueue($"deplacer {x} {y}");
    public void Bouton(BoutonSouris b, bool enfonce) => Appels.Enqueue($"bouton {b} {Sens(enfonce)}");
    public void Molette(int delta) => Appels.Enqueue($"molette {delta}");
    public void Touche(ushort code, bool enfoncee) => Appels.Enqueue($"touche {code} {Sens(enfoncee)}");
    public void Unicode(char unite, bool enfoncee) => Appels.Enqueue($"unicode {unite} {Sens(enfoncee)}");
    public void Elever() => Appels.Enqueue("elever");
    public void Redemarrer() => Appels.Enqueue("redemarrer");
}
