using System.Diagnostics;
using System.Text;
using static Depano.Linux.X11.Bibliotheque;

namespace Depano.Linux.Wayland;

/// <summary>
/// Écrit par le presse-papiers les caractères absents du clavier du parent, que le bureau refuse de taper. Le texte
/// qui s'y trouvait est remis ensuite. Passe par XWayland, qui partage son presse-papiers avec tout le bureau.
/// </summary>
internal sealed unsafe class PressePapiers : IDisposable
{
    private const int Perte = 29, Demande = 30, Reponse = 31;
    private const ulong Primaire = 1, Atome = 4;
    private const int TailleMaximum = 1 << 20;
    private const int LectureMs = 300, AnnonceMs = 300, CopieMs = 150, PropagationMs = 40, CollageMs = 700, RemiseMs = 2000;
    private readonly Lock _verrou = new();
    private readonly nint _affichage;
    private readonly ulong _fenetre, _papiers, _texteUtf8, _texteMime, _formats, _propriete;
    private readonly Thread _service;
    private volatile bool _fini;
    private bool _possede;
    private bool _aRemettre;
    private byte[] _contenu = [];
    private byte[]? _avant;
    private long _dernierCollage;
    private int _annonces, _lectures;

    private PressePapiers(nint affichage)
    {
        _affichage = affichage;
        _fenetre = XCreateSimpleWindow(affichage, XDefaultRootWindow(affichage), 0, 0, 1, 1, 0, 0, 0);
        _papiers = XInternAtom(affichage, "CLIPBOARD", 0);
        _texteUtf8 = XInternAtom(affichage, "UTF8_STRING", 0);
        _texteMime = XInternAtom(affichage, "text/plain;charset=utf-8", 0);
        _formats = XInternAtom(affichage, "TARGETS", 0);
        _propriete = XInternAtom(affichage, "DEPANO", 0);
        _service = new Thread(Servir) { IsBackground = true, Name = "Presse-papiers" };
        _service.Start();
    }

    /// <summary>Renvoie null sans XWayland.</summary>
    public static PressePapiers? Ouvrir()
    {
        try
        {
            return XOpenDisplay(null) is var affichage and not 0 ? new PressePapiers(affichage) : null;
        }
        catch (DllNotFoundException)
        {
            return null;
        }
    }

    /// <summary>Vrai si ce caractère se tape seul ou avec Maj, quelle que soit la disposition active du clavier.</summary>
    public bool SeTape(uint symbole)
    {
        lock (_verrou)
        {
            _ = XDisplayKeycodes(_affichage, out var minimum, out var maximum);
            var nombre = maximum - minimum + 1;
            var table = XGetKeyboardMapping(_affichage, (byte)minimum, nombre, out var parTouche);
            if (table is null) return false;
            var trouve = SeTape(new ReadOnlySpan<ulong>(table, nombre * parTouche), parTouche, symbole);
            _ = XFree((nint)table);
            return trouve;
        }
    }

    /// <summary>Chaque touche a quatre premières colonnes : seule et avec Maj, pour la première puis la seconde disposition.</summary>
    internal static bool SeTape(ReadOnlySpan<ulong> table, int parTouche, uint symbole)
    {
        bool premiere = false, seconde = parTouche < 4;
        for (var i = 0; i + parTouche <= table.Length; i += parTouche)
        {
            var touche = table.Slice(i, parTouche);
            premiere |= touche[..Math.Min(2, parTouche)].Contains(symbole);
            seconde |= parTouche >= 4 && touche[2..4].Contains(symbole);
        }
        return premiere && seconde;
    }

    /// <summary>Attend que le programme ait lu le texte, pour que la suite s'écrive après.</summary>
    public void Coller(string texte, Action effacerSelection, Action touchesColler)
    {
        lock (_verrou)
        {
            if (!_possede) _avant = Lire();
            _contenu = Encoding.UTF8.GetBytes(texte);
            _annonces = _lectures = 0;
            // Un programme désélectionne son texte dès qu'il perd cette sélection : le collage ne le remplacerait plus.
            if (XGetSelectionOwner(_affichage, Primaire) is var tenant && tenant != 0 && tenant != _fenetre)
            {
                effacerSelection();
                Attendre(() => false, PropagationMs);
            }
            Prendre(Primaire);
            Prendre(_papiers);
            _possede = _aRemettre = true;
            Attendre(() => _annonces > 0, AnnonceMs);
            // Le bureau en garde d'abord une copie : cette lecture n'est pas celle du programme.
            Attendre(() => _lectures > 0, CopieMs);
            Attendre(() => false, PropagationMs);
            _lectures = 0;
            touchesColler();
            Attendre(() => _lectures > 0, CollageMs);
            Attendre(() => false, PropagationMs);
            _dernierCollage = Stopwatch.GetTimestamp();
        }
    }

    public void Dispose()
    {
        _fini = true;
        _service.Join();
        if (_aRemettre) Remettre();
        // Laisse au bureau le temps de reprendre le texte remis.
        if (_possede) Attendre(() => false, AnnonceMs);
        _ = XCloseDisplay(_affichage);
    }

    private void Servir()
    {
        while (!_fini)
        {
            lock (_verrou)
            {
                Traiter();
                if (_aRemettre && Stopwatch.GetElapsedTime(_dernierCollage).TotalMilliseconds > RemiseMs) Remettre();
            }
            Thread.Sleep(20);
        }
    }

    private void Remettre()
    {
        _aRemettre = false;
        _ = XSetSelectionOwner(_affichage, Primaire, 0, 0);
        // Le parent, ou un autre programme, a copié autre chose entre-temps.
        if (!_possede) return;
        if (_avant is { } avant)
        {
            _contenu = avant;
            Prendre(_papiers);
        }
        else
        {
            _ = XSetSelectionOwner(_affichage, _papiers, 0, 0);
            _possede = false;
        }
        _ = XSync(_affichage, 0);
    }

    private void Prendre(ulong selection)
    {
        _ = XSetSelectionOwner(_affichage, selection, _fenetre, 0);
        _ = XSync(_affichage, 0);
    }

    private void Attendre(Func<bool> condition, int maximumMs)
    {
        var debut = Stopwatch.GetTimestamp();
        while (Stopwatch.GetElapsedTime(debut).TotalMilliseconds < maximumMs)
        {
            Traiter();
            if (condition()) return;
            Thread.Sleep(2);
        }
    }

    private byte[]? Lire()
    {
        byte[]? lu = null;
        var repondu = false;
        _ = XConvertSelection(_affichage, _papiers, _texteUtf8, _propriete, _fenetre, 0);
        _ = XFlush(_affichage);
        var debut = Stopwatch.GetTimestamp();
        while (!repondu && Stopwatch.GetElapsedTime(debut).TotalMilliseconds < LectureMs)
        {
            Traiter(e =>
            {
                repondu = true;
                if (((ulong*)e)[7] != 0) lu = LirePropriete();
            });
            Thread.Sleep(2);
        }
        return lu;
    }

    private byte[]? LirePropriete()
    {
        _ = XGetWindowProperty(_affichage, _fenetre, _propriete, 0, TailleMaximum / 4, 1, 0, out var type, out var format, out var nombre, out _, out var donnees);
        if (donnees == 0) return null;
        var lu = type == _texteUtf8 && format == 8 && nombre > 0 ? new ReadOnlySpan<byte>((void*)donnees, (int)nombre).ToArray() : null;
        _ = XFree(donnees);
        return lu;
    }

    private void Traiter(Action<nint>? reponse = null)
    {
        var e = stackalloc ulong[24];
        while (XPending(_affichage) > 0)
        {
            _ = XNextEvent(_affichage, e);
            switch ((int)e[0])
            {
                case Perte when e[5] == _papiers:
                    _possede = false;
                    break;
                case Demande:
                    Repondre(e);
                    break;
                case Reponse:
                    reponse?.Invoke((nint)e);
                    break;
            }
        }
    }

    private void Repondre(ulong* demande)
    {
        var (demandeur, selection, format, propriete) = (demande[5], demande[6], demande[7], demande[8]);
        if (propriete == 0) propriete = format;
        if (format == _formats)
        {
            var formats = stackalloc ulong[] { _formats, _texteUtf8, _texteMime };
            _ = XChangeProperty(_affichage, demandeur, propriete, Atome, 32, 0, formats, 3);
            if (selection == _papiers) _annonces++;
        }
        else if (format == _texteUtf8 || format == _texteMime)
        {
            fixed (byte* contenu = _contenu) _ = XChangeProperty(_affichage, demandeur, propriete, format, 8, 0, contenu, _contenu.Length);
            _lectures++;
        }
        else
        {
            propriete = 0;
        }
        var reponse = stackalloc ulong[24];
        new Span<ulong>(reponse, 24).Clear();
        (reponse[0], reponse[4], reponse[5], reponse[6], reponse[7], reponse[8]) = (Reponse, demandeur, selection, format, propriete, demande[9]);
        _ = XSendEvent(_affichage, demandeur, 0, 0, reponse);
        _ = XFlush(_affichage);
    }
}
