using System.ComponentModel;
using System.Diagnostics;
using System.Runtime.InteropServices;
using Depano.Windows.Bureau;
using Depano.Windows.Capture;
using Depano.Windows.Entrees;
using Depano.Windows.Video;

namespace Depano.Distance;

internal sealed record EcranAffiche(Zone Zone, int Numero, int Total);

/// <summary>Capture, encode et envoie l'écran depuis un seul fil. Un écran immobile n'envoie presque rien.</summary>
internal sealed class FluxVideo(Func<ICaptureEcran> capture, Action<uint, byte[]> envoyer, Action<EcranAffiche> annoncer,
    Action<bool> attente)
{
    // Répétitions qui affinent l'image après un changement.
    private const int Affinages = 10;
    // Au repos, une image de temps en temps révèle au téléphone la perte de la précédente.
    private static readonly TimeSpan Rappel = TimeSpan.FromSeconds(2);
    private static readonly TimeSpan PauseSansEcran = TimeSpan.FromMilliseconds(200);
    // Un simple changement de bureau échoue une fois ou deux.
    private const int EchecsAvantAttente = 3;

    private readonly Lock _verrou = new();
    private readonly DebitAdaptatif _debit = new();
    private readonly Stopwatch _depuisRapport = Stopwatch.StartNew();
    private long _octets;
    private int _imageCle;
    private int _choix;

    public string Encodeur { get; private set; } = "";
    public (int Debit, int ImagesParSeconde, double Echelle) Reglage
    {
        get { lock (_verrou) return (_debit.Debit, _debit.ImagesParSeconde, _debit.Echelle); }
    }

    /// <summary>Peut être appelée depuis un autre fil. Le changement est annoncé avec la première image.</summary>
    public void Choisir(int numero) => Interlocked.Exchange(ref _choix, numero);

    public void DemanderImageCle() => Interlocked.Exchange(ref _imageCle, 1);

    /// <summary>Rapport du téléphone. Sans pertes, il ne dit rien du réseau si presque rien n'a été envoyé.</summary>
    public void Rapport(double pertes, TimeSpan allerRetour)
    {
        lock (_verrou)
        {
            var envoye = Interlocked.Exchange(ref _octets, 0) * 8 / Math.Max(0.1, _depuisRapport.Elapsed.TotalSeconds);
            _depuisRapport.Restart();
            if (pertes >= 0.02 || envoye > _debit.Debit / 2) _debit.Rapport(pertes, allerRetour);
        }
    }

    public void Executer(CancellationToken arret)
    {
        // L'écran s'éteindrait ou le PC se mettrait en veille pendant une longue attente.
        SetThreadExecutionState(EtatContinu | SystemeRequis | AffichageRequis);
        using var bureau = new BureauActif();
        using var source = capture();
        EncodeurH264? encodeur = null;
        ImageEcran? derniere = null;
        EcranAffiche? annonce = null;
        var repetitions = 0;
        var echecs = 0;
        var horloge = Stopwatch.StartNew();
        var envoi = TimeSpan.Zero;
        try
        {
            while (!arret.IsCancellationRequested)
            {
                var (debit, cadence, echelle) = Reglage;
                var periode = TimeSpan.FromSeconds(1.0 / cadence);
                if (envoi + periode - horloge.Elapsed is { Ticks: > 0 } reste && arret.WaitHandle.WaitOne(reste)) break;

                if (bureau.Suivre()) (source as CaptureEcran)?.BureauChange();
                if (Interlocked.Exchange(ref _choix, 0) is var choix and not 0) source.Choisir(choix);
                ImageEcran? image;
                try
                {
                    if (source is CaptureEcran && !bureau.Accessible) throw new Win32Exception();
                    image = source.Capturer((int)periode.TotalMilliseconds);
                }
                catch (Win32Exception)
                {
                    // Bureau inaccessible, par exemple pendant une demande administrateur.
                    if (++echecs == EchecsAvantAttente) attente(true);
                    arret.WaitHandle.WaitOne(PauseSansEcran);
                    continue;
                }
                if (echecs >= EchecsAvantAttente)
                {
                    attente(false);
                    DemanderImageCle();
                }
                echecs = 0;

                if (image is not null) (derniere, repetitions) = (image, 0);
                else if (derniere is null || (Volatile.Read(ref _imageCle) == 0 && repetitions >= (echelle < 1 ? 2 : 1) * Affinages
                             && horloge.Elapsed - envoi < Rappel)) continue;
                else repetitions++;

                var affiche = new EcranAffiche(source.Zone with { Largeur = derniere.Largeur, Hauteur = derniere.Hauteur },
                    source.Numero, source.Total);
                if (affiche != annonce)
                {
                    if (affiche.Zone != annonce?.Zone) DemanderImageCle();
                    annoncer(annonce = affiche);
                }
                // Une image fixe a le temps de passer en pleine résolution, même sur un réseau lent.
                var aEncoder = echelle < 1 && repetitions < Affinages ? Reduction.Moitie(derniere) : derniere;
                if (encodeur is null || (encodeur.Largeur, encodeur.Hauteur) != (aEncoder.Largeur & ~1, aEncoder.Hauteur & ~1))
                {
                    encodeur?.Dispose();
                    encodeur = new EncodeurH264(aEncoder.Largeur, aEncoder.Hauteur, debit);
                }
                // L'encodeur répartit son débit sur sa propre cadence.
                encodeur.Debit = debit * EncodeurH264.Cadence / cadence;

                var cle = Interlocked.Exchange(ref _imageCle, 0) == 1;
                var h264 = encodeur.Encoder(aEncoder, cle);
                Encodeur = encodeur.Nom;
                envoi = horloge.Elapsed;
                if (h264.Length == 0)
                {
                    if (cle) DemanderImageCle();
                    continue;
                }
                Interlocked.Add(ref _octets, h264.Length);
                envoyer((uint)(envoi.TotalMilliseconds * 90), h264);
            }
        }
        finally
        {
            encodeur?.Dispose();
            SetThreadExecutionState(EtatContinu);
        }
    }

    private const uint EtatContinu = 0x80000000, SystemeRequis = 1, AffichageRequis = 2;

    [DllImport("kernel32.dll")] private static extern uint SetThreadExecutionState(uint etat);
}
