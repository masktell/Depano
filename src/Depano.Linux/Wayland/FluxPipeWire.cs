using System.Runtime.CompilerServices;
using System.Runtime.InteropServices;
using Depano.Commun;
using Microsoft.Win32.SafeHandles;

namespace Depano.Linux.Wayland;

/// <summary>Reçoit les images d'un écran partagé. Le bureau n'en envoie que lorsque l'écran change.</summary>
internal sealed unsafe class FluxPipeWire : IDisposable
{
    private const string Bibliotheque = "libpipewire-0.3.so.0";
    private const uint MemoireOrdinaire = 1 << 1 | 1 << 2; // SPA_DATA_MemPtr, SPA_DATA_MemFd
    private const int EtatErreur = -1, EtatFerme = 0;

    private readonly Lock _verrou = new();
    private readonly AutoResetEvent _recue = new(false);
    private GCHandle _moi;
    private nint _boucle, _contexte, _coeur, _flux;
    private Evenements* _evenements;
    private byte* _ecouteur;
    private ImageEcran? _derniere;
    private int _largeur, _hauteur;
    private volatile bool _perdu;

    static FluxPipeWire() => pw_init(0, 0);

    public FluxPipeWire(SafeFileHandle acces, uint numero, uint imagesParSeconde)
    {
        _moi = GCHandle.Alloc(this);
        try
        {
            _boucle = Exiger(pw_thread_loop_new("depano", 0));
            _contexte = Exiger(pw_context_new(pw_thread_loop_get_loop(_boucle), 0, 0));
            Verifier(pw_thread_loop_start(_boucle));
            pw_thread_loop_lock(_boucle);
            try
            {
                // PipeWire ferme lui-même l'accès qu'on lui confie.
                _coeur = Exiger(pw_context_connect_fd(_contexte, dup(acces), 0, 0));
                _flux = Exiger(pw_stream_new(_coeur, "depano", 0));
                _evenements = (Evenements*)NativeMemory.AllocZeroed((nuint)sizeof(Evenements));
                _evenements->EtatChange = &EtatChange;
                _evenements->ReglageChange = &ReglageChange;
                _evenements->Image = &ImagePrete;
                _ecouteur = (byte*)NativeMemory.AllocZeroed(128);
                pw_stream_add_listener(_flux, _ecouteur, _evenements, GCHandle.ToIntPtr(_moi));
                fixed (byte* formats = Pod.Formats(imagesParSeconde))
                {
                    var reglages = stackalloc byte*[1] { formats };
                    Verifier(pw_stream_connect(_flux, 0, numero, 1 | 4, reglages, 1)); // AUTOCONNECT | MAP_BUFFERS
                }
            }
            finally
            {
                pw_thread_loop_unlock(_boucle);
            }
        }
        catch
        {
            Dispose();
            throw;
        }
    }

    /// <summary>Dernière image arrivée depuis l'appel précédent, ou null après le délai.</summary>
    public ImageEcran? Attendre(int delaiMs)
    {
        _recue.WaitOne(delaiMs);
        lock (_verrou)
        {
            var image = _derniere;
            _derniere = null;
            if (image is null && _perdu) throw new EcranInaccessibleException();
            return image;
        }
    }

    public void Dispose()
    {
        if (_boucle != 0) pw_thread_loop_stop(_boucle);
        if (_flux != 0) pw_stream_destroy(_flux);
        if (_coeur != 0) _ = pw_core_disconnect(_coeur);
        if (_contexte != 0) pw_context_destroy(_contexte);
        if (_boucle != 0) pw_thread_loop_destroy(_boucle);
        (_flux, _coeur, _contexte, _boucle) = (0, 0, 0, 0);
        NativeMemory.Free(_evenements);
        NativeMemory.Free(_ecouteur);
        _evenements = null;
        _ecouteur = null;
        if (_moi.IsAllocated) _moi.Free();
    }

    private static nint Exiger(nint objet) => objet != 0 ? objet : throw new IOException("PipeWire indisponible");

    private static void Verifier(int resultat)
    {
        if (resultat < 0) throw new IOException($"PipeWire a répondu {resultat}");
    }

    private static FluxPipeWire De(nint moi) => (FluxPipeWire)GCHandle.FromIntPtr(moi).Target!;

    [UnmanagedCallersOnly(CallConvs = [typeof(CallConvCdecl)])]
    private static void EtatChange(nint moi, int avant, int etat, nint erreur)
    {
        if (etat != EtatErreur && (etat != EtatFerme || avant == EtatFerme)) return;
        var flux = De(moi);
        flux._perdu = true;
        flux._recue.Set();
    }

    [UnmanagedCallersOnly(CallConvs = [typeof(CallConvCdecl)])]
    private static void ReglageChange(nint moi, uint reglage, uint* pod)
    {
        if (pod is null || reglage != Pod.FormatChoisi) return;
        var flux = De(moi);
        if (Pod.LireTaille(new ReadOnlySpan<byte>(pod, (int)pod[0] + 8)) is not { } taille) return;
        (flux._largeur, flux._hauteur) = taille;
        fixed (byte* memoire = Pod.Memoire(MemoireOrdinaire))
        {
            var reglages = stackalloc byte*[1] { memoire };
            _ = pw_stream_update_params(flux._flux, reglages, 1);
        }
    }

    [UnmanagedCallersOnly(CallConvs = [typeof(CallConvCdecl)])]
    private static void ImagePrete(nint moi)
    {
        var flux = De(moi);
        // Seule la plus récente compte.
        Tampon* tampon = null;
        while (pw_stream_dequeue_buffer(flux._flux) is var suivant && suivant is not null)
        {
            if (tampon is not null) _ = pw_stream_queue_buffer(flux._flux, tampon);
            tampon = suivant;
        }
        if (tampon is null) return;
        flux.Copier(tampon->Contenu);
        _ = pw_stream_queue_buffer(flux._flux, tampon);
    }

    private void Copier(Contenu* contenu)
    {
        const int abimee = 1;
        if (contenu->NombreDonnees < 1) return;
        var donnees = contenu->Donnees;
        var morceau = donnees->Morceau;
        var ligne = _largeur * 4;
        if (donnees->Adresse is null || morceau->Taille == 0 || (morceau->Options & abimee) != 0 || ligne <= 0) return;
        var pas = morceau->Pas > 0 ? morceau->Pas : ligne;
        if (pas < ligne || morceau->Debut + (long)pas * (_hauteur - 1) + ligne > donnees->TailleMaximum) return;
        var pixels = new byte[ligne * _hauteur];
        for (var y = 0; y < _hauteur; y++)
            new ReadOnlySpan<byte>(donnees->Adresse + morceau->Debut + (long)y * pas, ligne).CopyTo(pixels.AsSpan(y * ligne));
        lock (_verrou) _derniere = new ImageEcran(pixels, _largeur, _hauteur);
        _recue.Set();
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct Evenements
    {
        public uint Version;
        public nint Detruit;
        public delegate* unmanaged[Cdecl]<nint, int, int, nint, void> EtatChange;
        public nint Controle, Zone;
        public delegate* unmanaged[Cdecl]<nint, uint, uint*, void> ReglageChange;
        public nint TamponAjoute, TamponRetire;
        public delegate* unmanaged[Cdecl]<nint, void> Image;
        public nint Vide, Commande, Declenche;
    }

    [StructLayout(LayoutKind.Sequential)] private struct Tampon { public Contenu* Contenu; }
    [StructLayout(LayoutKind.Sequential)] private struct Contenu { public uint NombreMeta, NombreDonnees; public nint Meta; public Donnees* Donnees; }
    [StructLayout(LayoutKind.Sequential)] private struct Morceau { public uint Debut, Taille; public int Pas, Options; }

    [StructLayout(LayoutKind.Sequential)]
    private struct Donnees
    {
        public uint Type, Options;
        public long Fichier;
        public uint Decalage, TailleMaximum;
        public byte* Adresse;
        public Morceau* Morceau;
    }

    [DllImport("libc")] private static extern int dup(SafeFileHandle fichier);
    [DllImport(Bibliotheque)] private static extern void pw_init(nint nombre, nint arguments);
    [DllImport(Bibliotheque)] private static extern nint pw_thread_loop_new(string nom, nint options);
    [DllImport(Bibliotheque)] private static extern nint pw_thread_loop_get_loop(nint boucle);
    [DllImport(Bibliotheque)] private static extern int pw_thread_loop_start(nint boucle);
    [DllImport(Bibliotheque)] private static extern void pw_thread_loop_stop(nint boucle);
    [DllImport(Bibliotheque)] private static extern void pw_thread_loop_lock(nint boucle);
    [DllImport(Bibliotheque)] private static extern void pw_thread_loop_unlock(nint boucle);
    [DllImport(Bibliotheque)] private static extern void pw_thread_loop_destroy(nint boucle);
    [DllImport(Bibliotheque)] private static extern nint pw_context_new(nint boucle, nint options, nuint taille);
    [DllImport(Bibliotheque)] private static extern nint pw_context_connect_fd(nint contexte, int fichier, nint options, nuint taille);
    [DllImport(Bibliotheque)] private static extern void pw_context_destroy(nint contexte);
    [DllImport(Bibliotheque)] private static extern int pw_core_disconnect(nint coeur);
    [DllImport(Bibliotheque)] private static extern nint pw_stream_new(nint coeur, string nom, nint options);
    [DllImport(Bibliotheque)] private static extern void pw_stream_add_listener(nint flux, byte* ecouteur, Evenements* evenements, nint donnees);
    [DllImport(Bibliotheque)] private static extern int pw_stream_connect(nint flux, int sens, uint cible, int options, byte** reglages, uint nombre);
    [DllImport(Bibliotheque)] private static extern int pw_stream_update_params(nint flux, byte** reglages, uint nombre);
    [DllImport(Bibliotheque)] private static extern Tampon* pw_stream_dequeue_buffer(nint flux);
    [DllImport(Bibliotheque)] private static extern int pw_stream_queue_buffer(nint flux, Tampon* tampon);
    [DllImport(Bibliotheque)] private static extern void pw_stream_destroy(nint flux);
}
