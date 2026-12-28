using Depano.Windows.Entrees;

namespace Depano.Windows.Capture;

/// <summary>Image de l'écran, 4 octets par pixel (bleu, vert, rouge, inutilisé), sans marge.</summary>
public sealed record ImageEcran(byte[] Bgra, int Largeur, int Hauteur);

/// <summary>À utiliser depuis un seul fil.</summary>
public interface ICaptureEcran : IDisposable
{
    Zone Zone { get; }

    /// <summary>Écran capturé, à partir de 1, et nombre d'écrans.</summary>
    int Numero { get; }
    int Total { get; }

    /// <summary>Change d'écran à la prochaine capture. Un numéro inconnu est ignoré.</summary>
    void Choisir(int numero);

    /// <summary>Renvoie null si l'écran n'a pas changé pendant le délai.</summary>
    ImageEcran? Capturer(int attenteMs);
}
