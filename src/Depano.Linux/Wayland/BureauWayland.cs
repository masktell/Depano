using Depano.Commun;

namespace Depano.Linux.Wayland;

/// <summary>
/// Écran et commandes d'un bureau Wayland, pour toute une séance : une nouvelle connexion ne fait pas redemander
/// l'accord du parent.
/// </summary>
internal sealed class BureauWayland : IBureau
{
    // Les écrans sont rangés côte à côte dans un repère propre à Dépano, pour retrouver celui que vise un déplacement.
    private const int Ecart = 100_000;
    private const int Gauche = 0x110, Droit = 0x111;
    private const uint Maj = 0xFFE1, Inser = 0xFF63, Espace = 0x20, Retour = 0xFF08;
    private readonly CancellationTokenSource _arret = new();
    private readonly PressePapiers? _papiers = PressePapiers.Ouvrir();
    private readonly Task<Portail?> _ouverture;

    public BureauWayland(string fichierAccord)
    {
        _ouverture = Task.Run(() => Portail.Ouvrir(fichierAccord, _arret.Token));
        Accord = _ouverture.ContinueWith(t => t.IsCompletedSuccessfully && t.Result is not null, TaskScheduler.Default);
        Fin = Finir();
    }

    /// <summary>Vrai une fois l'écran partagé, faux si le parent refuse ou si le bureau ne sait pas le faire.</summary>
    public Task<bool> Accord { get; }

    /// <summary>Terminée si le parent arrête le partage depuis son bureau.</summary>
    public Task Fin { get; }

    private async Task Finir()
    {
        if (await Accord) await (await _ouverture)!.Fermee;
    }

    public ICaptureEcran Capturer() => new Capture(_ouverture);

    public ISortie Commander(Action? redemarrer) => new Sortie(_ouverture, _papiers, redemarrer);

    public void Dispose()
    {
        _arret.Cancel();
        _papiers?.Dispose();
        _ouverture.ContinueWith(t => { if (t.IsCompletedSuccessfully) t.Result?.Dispose(); }, TaskScheduler.Default);
    }

    private sealed class Capture(Task<Portail?> ouverture) : ICaptureEcran
    {
        private FluxPipeWire? _flux;
        private int _choix;

        public Zone Zone { get; private set; }
        public int Numero { get; private set; } = 1;
        public int Total { get; private set; } = 1;

        public void Choisir(int numero) => _choix = numero;

        public ImageEcran? Capturer(int attenteMs)
        {
            if (!ouverture.IsCompletedSuccessfully || ouverture.Result is not { } portail) throw new EcranInaccessibleException();
            Total = portail.Ecrans.Count;
            if (_choix >= 1 && _choix <= Total && _choix != Numero)
            {
                Numero = _choix;
                Fermer();
            }
            _choix = 0;
            var ecran = portail.Ecrans[Numero - 1];
            try
            {
                if (_flux is null)
                {
                    using var acces = portail.OuvrirImages().GetAwaiter().GetResult();
                    _flux = new FluxPipeWire(acces, ecran.Numero, Encodage.Cadence);
                }
                if (_flux.Attendre(attenteMs) is not { } image) return null;
                ecran.Pixels = (image.Largeur, image.Hauteur);
                Zone = new Zone((Numero - 1) * Ecart, 0, image.Largeur, image.Hauteur);
                return image;
            }
            catch (Exception e) when (e is IOException or Tmds.DBus.Protocol.DBusExceptionBase or EcranInaccessibleException)
            {
                Fermer();
                throw new EcranInaccessibleException();
            }
        }

        public void Dispose() => Fermer();

        private void Fermer()
        {
            _flux?.Dispose();
            _flux = null;
        }
    }

    private sealed class Sortie(Task<Portail?> ouverture, PressePapiers? papiers, Action? redemarrer) : ISortie
    {
        // Entrée, Tabulation et Retour arrière, présentes sur tous les claviers.
        private const uint Speciales = 0xFF00;
        private readonly Assembleur _assembleur = new();
        private readonly Molette _molette = new();

        private Portail? Portail => ouverture.IsCompletedSuccessfully && ouverture.Result is { PeutAgir: true } p ? p : null;

        public void Deplacer(int x, int y)
        {
            if (Portail is not { } p) return;
            var numero = Math.Clamp(x / Ecart, 0, p.Ecrans.Count - 1);
            var (lx, ly) = p.Ecrans[numero].Situer(x - numero * Ecart, y);
            p.Deplacer(p.Ecrans[numero], lx, ly);
        }

        public void Bouton(BoutonSouris b, bool enfonce) => Portail?.Bouton(b == BoutonSouris.Gauche ? Gauche : Droit, enfonce);

        void ISortie.Molette(int delta)
        {
            if (_molette.Ajouter(delta) is var crans and not 0) Portail?.Molette(-crans);
        }

        public void Touche(ushort code, bool enfoncee)
        {
            if (Clavier.Touche(code) is { } symbole) Portail?.Touche(symbole, enfoncee);
        }

        public void Unicode(char unite, bool enfoncee)
        {
            if (!enfoncee || _assembleur.Ajouter(unite) is not { } caractere || Clavier.Caractere(caractere) is not { } symbole) return;
            if (Portail is not { } p) return;
            // Le bureau ne sait taper que les caractères du clavier, et laisse parfois AltGr enfoncée.
            if (papiers is null || symbole >= Speciales && symbole <= 0xFFFF || papiers.SeTape(symbole))
            {
                Taper(p, symbole);
                return;
            }
            papiers.Coller(char.ConvertFromUtf32(caractere), () =>
            {
                Taper(p, Espace);
                Taper(p, Retour);
            }, () =>
            {
                p.Touche(Maj, true);
                Taper(p, Inser);
                p.Touche(Maj, false);
            });
        }

        private static void Taper(Portail p, uint symbole)
        {
            p.Touche(symbole, true);
            p.Touche(symbole, false);
        }

        public void Elever() { }

        public void Redemarrer() => redemarrer?.Invoke();
    }
}
