using System.Net;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using Depano.Commun;
using Depano.Windows.Bureau;
using Depano.Windows.Capture;
using Depano.Windows.Reseau;
using Depano.Windows.Video;

namespace Depano.Systeme;

/// <summary>Ce qu'une séance demande au système. Le projet Depano.Linux propose les mêmes membres.</summary>
public static class Plateforme
{
    public const string Codec = "H264";
    public const string ParametresCodec = "level-asymmetry-allowed=1;packetization-mode=1;profile-level-id=42e01f";

    public static IEncodeur Encodeur(int largeur, int hauteur, int debit) => new EncodeurH264(largeur, hauteur, debit);

    public static ISuiviBureau SuivreBureau() => new Suivi();

    /// <summary>L'écran s'éteindrait ou le PC se mettrait en veille pendant une longue attente.</summary>
    public static IDisposable GarderEveille() => new Eveil();

    public static void Attacher(Socket prise) => RouteDirecte.Attacher(prise);

    public static IPAddress AdresseLocale() => RouteDirecte.AdresseLocale();

    private sealed class Suivi : ISuiviBureau
    {
        private readonly BureauActif _bureau = new();

        public void Suivre() => _bureau.Suivre();

        public void Suivre(ICaptureEcran capture)
        {
            var change = _bureau.Suivre();
            if (capture is not CaptureEcran ecran) return;
            if (change) ecran.BureauChange();
            if (!_bureau.Accessible) throw new EcranInaccessibleException();
        }

        public void Dispose() => _bureau.Dispose();
    }

    private sealed class Eveil : IDisposable
    {
        private const uint EtatContinu = 0x80000000, SystemeRequis = 1, AffichageRequis = 2;

        public Eveil() => _ = SetThreadExecutionState(EtatContinu | SystemeRequis | AffichageRequis);

        public void Dispose() => _ = SetThreadExecutionState(EtatContinu);

        [DllImport("kernel32.dll")] private static extern uint SetThreadExecutionState(uint etat);
    }
}
