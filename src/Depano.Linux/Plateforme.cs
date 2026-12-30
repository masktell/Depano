using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using Depano.Commun;
using Depano.Linux.Reseau;
using Depano.Linux.Video;

namespace Depano.Systeme;

/// <summary>Ce qu'une séance demande au système. Le projet Depano.Windows propose les mêmes membres.</summary>
public static class Plateforme
{
    public const string Codec = "VP8";
    public const string ParametresCodec = "";

    public static IEncodeur Encodeur(int largeur, int hauteur, int debit) => new EncodeurVp8(largeur, hauteur, debit);

    public static ISuiviBureau SuivreBureau() => new Suivi();

    /// <summary>L'écran s'éteindrait ou le PC se mettrait en veille pendant une longue attente.</summary>
    public static IDisposable GarderEveille() => new Eveil();

    public static void Attacher(Socket prise) => RouteDirecte.Attacher(prise);

    public static IPAddress AdresseLocale() => RouteDirecte.AdresseLocale();

    private sealed class Suivi : ISuiviBureau
    {
        public void Suivre() { }
        public void Suivre(ICaptureEcran capture) { }
        public void Dispose() { }
    }

    /// <summary>Le système lève l'interdiction de veille dès que ce programme auxiliaire s'arrête.</summary>
    private sealed class Eveil : IDisposable
    {
        private readonly Process? _garde;

        public Eveil()
        {
            try
            {
                // « cat » s'arrête avec Dépano, même si celui-ci disparaît sans prévenir.
                _garde = Process.Start(new ProcessStartInfo("systemd-inhibit",
                    ["--what=idle:sleep", "--who=Dépano C", "--why=Aide en cours", "cat"]) { RedirectStandardInput = true, RedirectStandardOutput = true });
            }
            catch (System.ComponentModel.Win32Exception)
            {
                // Sans systemd, les réglages de veille du PC restent en vigueur.
            }
        }

        public void Dispose()
        {
            _garde?.StandardInput.Close();
            _garde?.Dispose();
        }
    }
}
