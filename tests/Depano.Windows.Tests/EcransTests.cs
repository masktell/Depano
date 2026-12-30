using Depano.Commun;
using Depano.Windows.Capture;
using Depano.Windows.Entrees;

namespace Depano.Windows.Tests;

public class EcransTests
{
    private static readonly Zone Principal = new(0, 0, 1920, 1080);

    [Fact]
    public void Ordre_des_ecrans()
    {
        Zone gauche = new(-1280, 200, 1280, 1024), haut = new(0, -1080, 1920, 1080), droite = new(1920, 0, 1920, 1080);
        Assert.Equal([Principal, gauche, haut, droite], Ecrans.Ordonner([droite, haut, Principal, gauche]));
    }

    [Fact]
    [Trait("Type", "Bureau")]
    public void Ecran_principal_en_premier()
    {
        var ecrans = Ecrans.Lister();
        Assert.Equal((0, 0), (ecrans[0].X, ecrans[0].Y));
        Assert.All(ecrans, e => Assert.True(e.Largeur >= 640 && e.Hauteur >= 480));
    }

    private sealed class DxgiFictive(Zone zone) : ICaptureZone
    {
        public Zone Zone => zone;
        public ImageEcran? Capturer(int attenteMs) => new(new byte[16], 2, 2);
        public void Dispose() { }
    }

    private readonly List<Zone> _ecrans = [Principal, new(-1920, 0, 1920, 1080)];

    private CaptureEcran Creer() => new(zone => new DxgiFictive(zone), TimeProvider.System, () => _ecrans);

    [Fact]
    public void Choix_d_un_ecran()
    {
        using var c = Creer();
        c.Capturer(0);
        Assert.Equal((1, 2, Principal), (c.Numero, c.Total, c.Zone));
        c.Choisir(2);
        c.Capturer(0);
        Assert.Equal((2, 2, _ecrans[1]), (c.Numero, c.Total, c.Zone));
    }

    [Theory]
    [InlineData(0)]
    [InlineData(3)]
    [InlineData(-1)]
    public void Choix_hors_limites(int numero)
    {
        using var c = Creer();
        c.Choisir(2);
        c.Capturer(0);
        c.Choisir(numero);
        c.Capturer(0);
        Assert.Equal(2, c.Numero);
    }

    [Fact]
    public void Ecran_debranche()
    {
        using var c = Creer();
        c.Choisir(2);
        c.Capturer(0);
        _ecrans.RemoveAt(1);
        c.Capturer(0);
        Assert.Equal((1, 1, Principal), (c.Numero, c.Total, c.Zone));
    }

    [Fact]
    public void Ecran_deplace()
    {
        using var c = Creer();
        c.Choisir(2);
        c.Capturer(0);
        _ecrans[1] = new Zone(1920, 0, 1920, 1080);
        c.Capturer(0);
        Assert.Equal(_ecrans[1], c.Zone);
    }
}
