using Depano.Commun;
using Depano.Windows.Capture;

namespace Depano.Windows.Video;

/// <summary>Conversion vers le format des encodeurs : BT.709, plage réduite.</summary>
internal static class ConversionNv12
{
    /// <summary>Écrit <paramref name="largeur"/> × <paramref name="hauteur"/> pixels, deux nombres pairs.</summary>
    public static unsafe void Convertir(ImageEcran image, int largeur, int hauteur, nint destination)
    {
        fixed (byte* pixels = image.Bgra)
        {
            var source = pixels;
            var ligneSource = image.Largeur * 4;
            Parallel.For(0, hauteur / 2, paire =>
            {
                var haut = source + (long)paire * 2 * ligneSource;
                var bas = haut + ligneSource;
                var y1 = (byte*)destination + (long)paire * 2 * largeur;
                var y2 = y1 + largeur;
                var uv = (byte*)destination + (long)largeur * hauteur + (long)paire * largeur;
                for (var x = 0; x < largeur; x += 2, haut += 8, bas += 8)
                {
                    y1[x] = Luminance(haut);
                    y1[x + 1] = Luminance(haut + 4);
                    y2[x] = Luminance(bas);
                    y2[x + 1] = Luminance(bas + 4);
                    var b = haut[0] + haut[4] + bas[0] + bas[4];
                    var g = haut[1] + haut[5] + bas[1] + bas[5];
                    var r = haut[2] + haut[6] + bas[2] + bas[6];
                    uv[x] = (byte)(((-26 * r - 87 * g + 112 * b + 512) >> 10) + 128);
                    uv[x + 1] = (byte)(((112 * r - 102 * g - 10 * b + 512) >> 10) + 128);
                }
            });
        }
    }

    private static unsafe byte Luminance(byte* p) => (byte)(((47 * p[2] + 157 * p[1] + 16 * p[0] + 128) >> 8) + 16);
}
