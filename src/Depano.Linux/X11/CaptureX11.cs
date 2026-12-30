using Depano.Commun;
using static Depano.Linux.X11.Bibliotheque;

namespace Depano.Linux.X11;

/// <summary>Copie l'écran affiché par X11, par une mémoire partagée quand c'est possible.</summary>
public sealed unsafe class CaptureX11 : ICaptureEcran
{
    private const int PauseMs = 15;
    private readonly nint _affichage;
    private readonly ulong _racine;
    private MemoirePartagee* _memoire;
    private Image* _partagee;
    private bool _sansPartage;
    private byte[]? _precedente;
    private int _choix;

    public CaptureX11()
    {
        _affichage = XOpenDisplay(null);
        if (_affichage == 0) throw new InvalidOperationException("Affichage X11 inaccessible");
        _racine = XDefaultRootWindow(_affichage);
        _sansPartage = XShmQueryExtension(_affichage) == 0;
    }

    public Zone Zone { get; private set; }
    public int Numero { get; private set; } = 1;
    public int Total { get; private set; } = 1;

    public void Choisir(int numero) => _choix = numero;

    public ImageEcran? Capturer(int attenteMs)
    {
        SuivreEcrans();
        var fin = Environment.TickCount64 + attenteMs;
        while (true)
        {
            if (Copier() is { } image) return image;
            if (Environment.TickCount64 >= fin) return null;
            Thread.Sleep(PauseMs);
        }
    }

    public void Dispose()
    {
        Liberer();
        _ = XCloseDisplay(_affichage);
    }

    /// <summary>Un écran débranché laisse la place au principal.</summary>
    private void SuivreEcrans()
    {
        var ecrans = Lister();
        if (ecrans.Count == 0) throw new EcranInaccessibleException();
        if (_choix >= 1 && _choix <= ecrans.Count) Numero = _choix;
        _choix = 0;
        if (Numero > ecrans.Count) Numero = 1;
        Total = ecrans.Count;
        if (ecrans[Numero - 1] == Zone) return;
        Zone = ecrans[Numero - 1];
        _precedente = null;
        Liberer();
    }

    private List<Zone> Lister()
    {
        var liste = XRRGetMonitors(_affichage, _racine, 1, out var nombre);
        if (liste is null) return [];
        var zones = new List<(Zone Zone, bool Principal)>();
        for (var i = 0; i < nombre; i++)
            zones.Add((new Zone(liste[i].X, liste[i].Y, liste[i].Largeur, liste[i].Hauteur), liste[i].Principal != 0));
        XRRFreeMonitors(liste);
        return Ordonner(zones);
    }

    /// <summary>Écran principal en premier, puis de gauche à droite et de haut en bas.</summary>
    internal static List<Zone> Ordonner(IEnumerable<(Zone Zone, bool Principal)> ecrans) =>
        [.. ecrans.Where(e => e.Zone is { Largeur: > 0, Hauteur: > 0 }).OrderBy(e => !e.Principal).ThenBy(e => e.Zone.X).ThenBy(e => e.Zone.Y).Select(e => e.Zone)];

    /// <summary>Renvoie null si rien n'a changé depuis la dernière copie.</summary>
    private ImageEcran? Copier()
    {
        if (!_sansPartage && _partagee is null && !Partager()) _sansPartage = true;
        if (!_sansPartage)
        {
            if (XShmGetImage(_affichage, _racine, _partagee, Zone.X, Zone.Y, TousLesPlans) == 0) throw new EcranInaccessibleException();
            return Comparer(_partagee);
        }
        var image = XGetImage(_affichage, _racine, Zone.X, Zone.Y, (uint)Zone.Largeur, (uint)Zone.Hauteur, TousLesPlans, ZPixmap);
        if (image is null) throw new EcranInaccessibleException();
        try
        {
            return Comparer(image);
        }
        finally
        {
            _ = image->Detruire(image);
        }
    }

    private ImageEcran? Comparer(Image* image)
    {
        if (image->BitsParPixel != 32) throw new NotSupportedException("Affichage sans couleurs 24 bits");
        var ligne = Zone.Largeur * 4;
        if (_precedente is { } avant)
        {
            var pareille = true;
            for (var y = 0; y < Zone.Hauteur && pareille; y++)
                pareille = new ReadOnlySpan<byte>(image->Donnees + (long)y * image->OctetsParLigne, ligne).SequenceEqual(avant.AsSpan(y * ligne, ligne));
            if (pareille) return null;
        }
        var pixels = new byte[ligne * Zone.Hauteur];
        for (var y = 0; y < Zone.Hauteur; y++)
            new ReadOnlySpan<byte>(image->Donnees + (long)y * image->OctetsParLigne, ligne).CopyTo(pixels.AsSpan(y * ligne));
        _precedente = pixels;
        return new ImageEcran(pixels, Zone.Largeur, Zone.Hauteur);
    }

    private bool Partager()
    {
        const int creer = 0x380, supprimer = 0; // IPC_CREAT | 0600, IPC_RMID
        var ecran = XDefaultScreen(_affichage);
        var memoire = (MemoirePartagee*)System.Runtime.InteropServices.NativeMemory.AllocZeroed((nuint)sizeof(MemoirePartagee));
        var image = XShmCreateImage(_affichage, XDefaultVisual(_affichage, ecran), (uint)XDefaultDepth(_affichage, ecran), ZPixmap, 0, memoire,
            (uint)Zone.Largeur, (uint)Zone.Hauteur);
        if (image is null)
        {
            System.Runtime.InteropServices.NativeMemory.Free(memoire);
            return false;
        }
        memoire->Numero = shmget(0, (nuint)(image->OctetsParLigne * (long)image->Hauteur), creer);
        memoire->Adresse = memoire->Numero < 0 ? -1 : shmat(memoire->Numero, 0, 0);
        var reussi = memoire->Adresse != -1 && XShmAttach(_affichage, memoire) != 0;
        _ = XSync(_affichage, 0);
        // Déjà rattachée des deux côtés, la mémoire disparaît d'elle-même avec le programme.
        if (memoire->Numero >= 0) _ = shmctl(memoire->Numero, supprimer, 0);
        image->Donnees = memoire->Adresse == -1 ? null : (byte*)memoire->Adresse;
        _partagee = image;
        _memoire = memoire;
        // Un serveur distant accepte le partage mais ne peut pas écrire.
        if (reussi && XShmGetImage(_affichage, _racine, image, Zone.X, Zone.Y, TousLesPlans) != 0) return true;
        Liberer();
        return false;
    }

    private void Liberer()
    {
        if (_partagee is null) return;
        if (_partagee->Donnees is not null)
        {
            _ = XShmDetach(_affichage, _memoire);
            _ = XSync(_affichage, 0);
            _partagee->Donnees = null;
            _ = shmdt(_memoire->Adresse);
        }
        _ = _partagee->Detruire(_partagee);
        System.Runtime.InteropServices.NativeMemory.Free(_memoire);
        _partagee = null;
        _memoire = null;
    }
}
