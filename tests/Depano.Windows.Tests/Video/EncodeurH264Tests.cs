using Depano.Commun;
using System.Diagnostics;
using Depano.Windows.Capture;
using Depano.Windows.Video;
using Xunit.Abstractions;

namespace Depano.Windows.Tests.Video;

public class EncodeurH264Tests(ITestOutputHelper sortie)
{
    private const int Debit = 2_000_000;

    /// <summary>Quatre couleurs, et des traits fins comme ceux d'un texte.</summary>
    private static ImageEcran Mire(int largeur, int hauteur, int decalage = 0)
    {
        (byte B, byte G, byte R)[] couleurs = [(0, 0, 200), (0, 200, 0), (200, 0, 0), (230, 230, 230)];
        var bgra = new byte[largeur * hauteur * 4];
        for (var y = 0; y < hauteur; y++)
        for (var x = 0; x < largeur; x++)
        {
            var c = couleurs[(x * 2 / largeur) + 2 * (y * 2 / hauteur)];
            var trait = y % 16 is > 4 and < 12 && (x + decalage) % 7 < 2 && y > hauteur * 3 / 4;
            var i = (y * largeur + x) * 4;
            (bgra[i], bgra[i + 1], bgra[i + 2]) = trait ? ((byte)20, (byte)20, (byte)20) : c;
        }
        return new ImageEcran(bgra, largeur, hauteur);
    }

    /// <summary>Détails fins, différents à chaque image, que l'encodeur peut simplifier selon le débit.</summary>
    private static ImageEcran Grain(int largeur, int hauteur, int graine)
    {
        var hasard = new Random(graine);
        var bgra = new byte[largeur * hauteur * 4];
        for (var i = 0; i < bgra.Length; i += 4)
            bgra.AsSpan(i, 3).Fill((byte)(100 + i / 4 % largeur / 20 + hasard.Next(-30, 30)));
        return new ImageEcran(bgra, largeur, hauteur);
    }

    private static List<int> Unites(byte[] h264)
    {
        var types = new List<int>();
        for (var i = 0; i + 3 < h264.Length; i++)
            if (h264[i] == 0 && h264[i + 1] == 0 && h264[i + 2] == 1)
                types.Add(h264[i + 3] & 0x1F);
        return types;
    }

    private static void EstAutonome(byte[] h264)
    {
        var unites = Unites(h264);
        Assert.Contains(7, unites);
        Assert.Contains(8, unites);
        Assert.Contains(5, unites);
    }

    [Theory, InlineData(true), InlineData(false)]
    public void Images_cles_et_images_legeres(bool materiel)
    {
        using var encodeur = new EncodeurH264(1280, 720, Debit, materiel);
        var mire = Mire(1280, 720);
        var premiere = encodeur.Encoder(mire, false);
        EstAutonome(premiere);

        byte[] derniere = [];
        for (var i = 0; i < 40; i++)
        {
            derniere = encodeur.Encoder(mire, false);
            Assert.True(Unites(derniere).Contains(1), $"Image {i} : {string.Join(' ', Unites(derniere))}");
            Assert.DoesNotContain(5, Unites(derniere));
        }
        Assert.True(derniere.Length < premiere.Length / 20, $"{derniere.Length} sur {premiere.Length}");
        EstAutonome(encodeur.Encoder(mire, true));
        Assert.DoesNotContain(5, Unites(encodeur.Encoder(mire, false)));
    }

    [Theory]
    [InlineData(1280, 720, true)]
    [InlineData(1920, 1200, true)]
    [InlineData(1920, 1080, false)]
    [InlineData(1367, 769, true)]
    [InlineData(1367, 769, false)]
    public void Image_fidele(int largeur, int hauteur, bool materiel)
    {
        using var encodeur = new EncodeurH264(largeur, hauteur, Debit, materiel);
        using var decodeur = new DecodeurDeTest();
        byte[]? image = null;
        for (var i = 0; i < 20; i++)
        {
            var h264 = encodeur.Encoder(Mire(largeur, hauteur, i / 10), false);
            image = decodeur.Decoder(h264);
            // Une image entre, une image sort.
            Assert.True(image is not null, $"Image {i} : {h264.Length} octets, unités {string.Join(' ', Unites(h264))}");
        }
        var (l, h) = (largeur & ~1, hauteur & ~1);
        Assert.Equal((l, h), (decodeur.Largeur, decodeur.Hauteur));

        var attendue = Mire(largeur, hauteur, 1).Bgra;
        double ecart = 0;
        for (var y = 0; y < h; y++)
        for (var x = 0; x < l; x++)
        {
            double Y = image![y * l + x] - 16;
            var c = l * h + y / 2 * l + (x & ~1);
            double u = image[c] - 128, v = image[c + 1] - 128;
            var i = (y * largeur + x) * 4;
            ecart += Math.Abs(Math.Clamp(1.164 * Y + 2.112 * u, 0, 255) - attendue[i])
                + Math.Abs(Math.Clamp(1.164 * Y - 0.213 * u - 0.533 * v, 0, 255) - attendue[i + 1])
                + Math.Abs(Math.Clamp(1.164 * Y + 1.793 * v, 0, 255) - attendue[i + 2]);
        }
        ecart /= l * h * 3;
        sortie.WriteLine($"{encodeur.Nom} : écart {ecart:F1}");
        Assert.True(ecart < 8, $"Écart moyen {ecart:F1}");
    }

    [Theory, InlineData(true), InlineData(false)]
    public void Debit_modifie_en_marche(bool materiel)
    {
        using var encodeur = new EncodeurH264(1280, 720, 3_000_000, materiel);
        var images = Enumerable.Range(0, 30).Select(i => Grain(1280, 720, i)).ToArray();
        foreach (var debit in new[] { 3_000_000, 1_000_000, 3_000_000 })
        {
            encodeur.Debit = debit;
            for (var i = 0; i < 20; i++) encodeur.Encoder(images[i], false);
            var octets = 0;
            for (var i = 0; i < 3 * EncodeurH264.Cadence; i++)
                octets += encodeur.Encoder(images[i % 30], false).Length;
            var mesure = octets * 8 / 3;
            sortie.WriteLine($"{encodeur.Nom} : {mesure} pour {debit}");
            Assert.InRange(mesure, debit * 0.7, debit * 1.3);
        }
    }

    [Fact]
    public void Duree_par_image()
    {
        using var encodeur = new EncodeurH264(1920, 1200, Debit);
        var images = Enumerable.Range(0, 2).Select(i => Mire(1920, 1200, i)).ToArray();
        encodeur.Encoder(images[0], false);
        var chrono = Stopwatch.StartNew();
        for (var i = 0; i < 40; i++) encodeur.Encoder(images[i % 2], false);
        var duree = chrono.Elapsed.TotalMilliseconds / 40;
        sortie.WriteLine($"{encodeur.Nom} : {duree:F1} ms par image");
        Assert.True(duree < 50, $"{duree:F1} ms");
    }
}
