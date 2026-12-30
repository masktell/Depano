using Depano.Commun;
using Depano.Windows.Entrees;

namespace Depano.Windows.Tests.Entrees;

public class CoordonneesTests
{
    [Theory]
    [InlineData(0, 0, 0, 0)]
    [InlineData(1919, 1079, 65535, 65535)]
    public void Un_ecran(int x, int y, int ax, int ay) =>
        Assert.Equal((ax, ay), Coordonnees.VersAbsolu(x, y, new Zone(0, 0, 1920, 1080)));

    [Theory]
    [InlineData(-1920, 0)]
    [InlineData(1919, 65535)]
    public void Second_ecran_a_gauche(int x, int ax) =>
        Assert.Equal(ax, Coordonnees.VersAbsolu(x, 0, new Zone(-1920, 0, 3840, 1080)).X);

    [Fact]
    public void Position_hors_du_bureau_ramenee_au_bord() =>
        Assert.Equal((65535, 0), Coordonnees.VersAbsolu(5000, -10, new Zone(0, 0, 1920, 1080)));
}
