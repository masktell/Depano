using Depano.Commun;
using Depano.Windows.Capture;
using Depano.Windows.Entrees;

namespace Depano.Windows.Tests;

[Trait("Type", "Bureau")]
public class RetourDxgiTests
{
    private sealed class Horloge : TimeProvider
    {
        public long Millisecondes { get; set; }
        public override long TimestampFrequency => 1000;
        public override long GetTimestamp() => Millisecondes;
    }

    private sealed class DxgiFictive : ICaptureZone
    {
        public Zone Zone => new(0, 0, 2, 2);
        public ImageEcran? Capturer(int attenteMs) => new(new byte[16], 2, 2);
        public void Dispose() { }
    }

    [Fact]
    public void Retour_a_dxgi()
    {
        var horloge = new Horloge();
        var (essais, disponible) = (0, false);
        using var c = new CaptureEcran(_ =>
        {
            essais++;
            return disponible ? new DxgiFictive() : throw new InvalidOperationException();
        }, horloge, Ecrans.Lister);

        c.Capturer(0);
        Assert.Equal(("GDI", 3), (c.Methode, essais));
        horloge.Millisecondes = 4900;
        c.Capturer(0);
        Assert.Equal(3, essais);

        horloge.Millisecondes = 5000;
        c.Capturer(0);
        Assert.Equal(4, essais);
        c.Capturer(0);
        Assert.Equal(4, essais);

        disponible = true;
        horloge.Millisecondes = 10_000;
        Assert.NotNull(c.Capturer(0));
        Assert.Equal(("DXGI", 5), (c.Methode, essais));
    }
}
