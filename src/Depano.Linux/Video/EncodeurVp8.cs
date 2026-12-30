using System.Runtime.InteropServices;
using Depano.Commun;

namespace Depano.Linux.Video;

/// <summary>Encode l'écran en VP8, que tous les téléphones savent lire. À utiliser depuis un seul fil.</summary>
public sealed class EncodeurVp8 : IEncodeur
{
    private const int FilsMaximum = 4;
    private nint _encodeur;
    private int _debit;

    public EncodeurVp8(int largeur, int hauteur, int debit)
    {
        (Largeur, Hauteur, _debit) = (largeur & ~1, hauteur & ~1, debit);
        _encodeur = Ouvrir(Largeur, Hauteur, debit / 1000, Encodage.Cadence, Math.Clamp(Environment.ProcessorCount - 1, 1, FilsMaximum));
        if (_encodeur == 0) throw new InvalidOperationException("Encodeur VP8 indisponible");
    }

    public int Largeur { get; }
    public int Hauteur { get; }
    public string Nom => "VP8";

    public int Debit
    {
        get => _debit;
        set
        {
            if (value == _debit) return;
            _debit = value;
            _ = ChangerDebit(_encodeur, value / 1000);
        }
    }

    public unsafe byte[] Encoder(ImageEcran image, bool imageCle)
    {
        ObjectDisposedException.ThrowIf(_encodeur == 0, this);
        if (image.Largeur < Largeur || image.Hauteur < Hauteur) throw new ArgumentException("Image trop petite", nameof(image));
        fixed (byte* pixels = image.Bgra)
        {
            var taille = EncoderImage(_encodeur, pixels, image.Largeur * 4, imageCle ? 1 : 0, out var sortie);
            if (taille < 0) throw new InvalidOperationException("Encodage VP8 impossible");
            return taille == 0 ? [] : new ReadOnlySpan<byte>(sortie, taille).ToArray();
        }
    }

    public void Dispose()
    {
        if (_encodeur == 0) return;
        Fermer(_encodeur);
        _encodeur = 0;
    }

    private const string Bibliotheque = "libdepanovp8.so";
    [DllImport(Bibliotheque, EntryPoint = "depano_vp8_ouvrir")] private static extern nint Ouvrir(int largeur, int hauteur, int kbits, int cadence, int fils);
    [DllImport(Bibliotheque, EntryPoint = "depano_vp8_debit")] private static extern int ChangerDebit(nint encodeur, int kbits);
    [DllImport(Bibliotheque, EntryPoint = "depano_vp8_encoder")] private static extern unsafe int EncoderImage(nint encodeur, byte* bgrx, int ligne, int cle, out byte* sortie);
    [DllImport(Bibliotheque, EntryPoint = "depano_vp8_fermer")] private static extern void Fermer(nint encodeur);
}
