using Depano.Windows.Capture;

namespace Depano.Windows.Video;

public static class Reduction
{
    /// <summary>Divise la largeur et la hauteur par deux, en faisant la moyenne des pixels voisins.</summary>
    public static ImageEcran Moitie(ImageEcran image)
    {
        var (largeur, hauteur) = (image.Largeur / 2, image.Hauteur / 2);
        var (source, ligne) = (image.Bgra, image.Largeur * 4);
        var reduite = new byte[largeur * hauteur * 4];
        Parallel.For(0, hauteur, y =>
        {
            for (var i = 0; i < largeur * 4; i++)
            {
                var s = y * 2 * ligne + i / 4 * 8 + i % 4;
                reduite[y * largeur * 4 + i] =
                    (byte)((source[s] + source[s + 4] + source[s + ligne] + source[s + ligne + 4] + 2) / 4);
            }
        });
        return new ImageEcran(reduite, largeur, hauteur);
    }
}
