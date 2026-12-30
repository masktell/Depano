namespace Depano.Commun;

/// <summary>Encode l'écran : une image entre, une image sort. À utiliser depuis un seul fil.</summary>
public interface IEncodeur : IDisposable
{
    /// <summary>Dimensions encodées, ramenées à des nombres pairs.</summary>
    int Largeur { get; }
    int Hauteur { get; }
    string Nom { get; }
    int Debit { get; set; }

    /// <summary>Renvoie une image vide si l'encodeur l'a sautée. Une image clé se décode sans les précédentes.</summary>
    byte[] Encoder(ImageEcran image, bool imageCle);
}

public static class Encodage
{
    /// <summary>Images par seconde sur lesquelles l'encodeur répartit le débit.</summary>
    public const int Cadence = 20;
}

/// <summary>Capture momentanément impossible, par exemple pendant une demande administrateur.</summary>
public sealed class EcranInaccessibleException : Exception;

/// <summary>Rattache un fil à ce que le système affiche. Chaque fil possède sa propre instance.</summary>
public interface ISuiviBureau : IDisposable
{
    /// <summary>À appeler avant chaque action.</summary>
    void Suivre();

    /// <summary>À appeler avant chaque image. Lève EcranInaccessibleException si le système cache l'écran.</summary>
    void Suivre(ICaptureEcran capture);
}
