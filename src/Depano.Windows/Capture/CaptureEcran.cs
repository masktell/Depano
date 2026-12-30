using Depano.Commun;
using Depano.Windows.Bureau;
using Depano.Windows.Entrees;

namespace Depano.Windows.Capture;

/// <summary>
/// Capture DXGI, avec repli sur GDI après trois échecs consécutifs. DXGI est ensuite retenté
/// toutes les 5 secondes.
/// </summary>
public sealed class CaptureEcran : ICaptureEcran
{
    private const int EchecsMaximum = 3;
    private const int PauseMs = 50;
    private static readonly TimeSpan DelaiReprise = TimeSpan.FromSeconds(5);
    private readonly Func<Zone, ICaptureZone> _ouvrirDxgi;
    private readonly Func<IReadOnlyList<Zone>> _lister;
    private readonly TimeProvider _horloge;
    private CaptureGdi? _gdi;
    private ICaptureZone? _dxgi;
    private long _dernierEchec;
    private int _echecs;
    private bool _imageComplete = true;
    private int _choix;

    public CaptureEcran() : this(zone => new CaptureDxgi(zone), TimeProvider.System, Ecrans.Lister) { }

    internal CaptureEcran(Func<Zone, ICaptureZone> ouvrirDxgi, TimeProvider horloge, Func<IReadOnlyList<Zone>> lister) =>
        (_ouvrirDxgi, _horloge, _lister) = (ouvrirDxgi, horloge, lister);

    public Zone Zone { get; private set; }
    public int Numero { get; private set; } = 1;
    public int Total { get; private set; } = 1;
    public string Methode { get; private set; } = "DXGI";

    /// <summary>À appeler quand le fil a changé de bureau : DXGI est retenté.</summary>
    public void BureauChange()
    {
        FermerDxgi();
        _echecs = 0;
    }

    public void Choisir(int numero) => _choix = numero;

    public ImageEcran? Capturer(int attenteMs)
    {
        PixelsPhysiques.Activer();
        SuivreEcrans();
        if (_echecs == EchecsMaximum && _horloge.GetElapsedTime(_dernierEchec) >= DelaiReprise) _echecs--;
        while (_echecs < EchecsMaximum)
        {
            try
            {
                _dxgi ??= _ouvrirDxgi(Zone);
                var image = _dxgi.Capturer(attenteMs);
                _echecs = 0;
                // Écran immobile juste après une recréation : DXGI ne fournit rien, GDI complète.
                if (image is null && _imageComplete) return CapturerGdi(attenteMs, "DXGI");
                return image is null ? null : Noter(image, "DXGI");
            }
            catch (Exception e) when (e is SharpGen.Runtime.SharpGenException
                or NotSupportedException or InvalidOperationException)
            {
                FermerDxgi();
                _echecs++;
                _dernierEchec = _horloge.GetTimestamp();
                Thread.Sleep(PauseMs);
            }
        }
        return CapturerGdi(attenteMs, "GDI");
    }

    public void Dispose()
    {
        FermerDxgi();
        _gdi?.Dispose();
    }

    private ImageEcran? CapturerGdi(int attenteMs, string methode)
    {
        _gdi ??= new CaptureGdi(Zone);
        if (_imageComplete) _gdi.Oublier();
        var image = _gdi.Capturer(attenteMs);
        return image is null ? null : Noter(image, methode);
    }

    /// <summary>Un écran débranché laisse la place au principal ; déplacé ou redimensionné, il est rouvert.</summary>
    private void SuivreEcrans()
    {
        var ecrans = _lister();
        if (ecrans.Count == 0) return; // bureau en cours de changement
        if (_choix >= 1 && _choix <= ecrans.Count) Numero = _choix;
        _choix = 0;
        if (Numero > ecrans.Count) Numero = 1;
        Total = ecrans.Count;
        if (ecrans[Numero - 1] == Zone) return;
        Zone = ecrans[Numero - 1];
        BureauChange();
        _gdi?.Dispose();
        _gdi = null;
    }

    private ImageEcran Noter(ImageEcran image, string methode)
    {
        (Methode, _imageComplete) = (methode, false);
        return image;
    }

    private void FermerDxgi()
    {
        _dxgi?.Dispose();
        _dxgi = null;
        _imageComplete = true;
    }
}
