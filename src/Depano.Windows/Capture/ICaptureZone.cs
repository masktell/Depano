using Depano.Commun;
using Depano.Windows.Entrees;

namespace Depano.Windows.Capture;

/// <summary>Capture d'une zone fixe du bureau, celle d'un écran. À utiliser depuis un seul fil.</summary>
internal interface ICaptureZone : IDisposable
{
    Zone Zone { get; }

    /// <summary>Renvoie null si la zone n'a pas changé pendant le délai.</summary>
    ImageEcran? Capturer(int attenteMs);
}
