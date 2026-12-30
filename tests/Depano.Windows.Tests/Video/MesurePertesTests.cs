using Depano.Commun;
using Depano.Windows.Video;

namespace Depano.Windows.Tests.Video;

public class MesurePertesTests
{
    private readonly MesurePertes _mesure = new();
    private static TimeSpan S(double secondes) => TimeSpan.FromSeconds(secondes);

    [Fact]
    public void Taux_sur_la_periode()
    {
        Assert.Null(_mesure.Ajouter(1000, 5, S(0)));
        Assert.Equal(0.1, _mesure.Ajouter(1100, 15, S(1)));
        Assert.Equal(0, _mesure.Ajouter(1200, 15, S(2)));
        // Un paquet renvoyé peut faire baisser le total des pertes.
        Assert.Equal(0, _mesure.Ajouter(1300, 12, S(3)));
    }

    [Fact]
    public void Rapports_rapproches_cumules()
    {
        _mesure.Ajouter(0, 0, S(0));
        Assert.Null(_mesure.Ajouter(50, 10, S(0.3)));
        Assert.Equal(0.1, _mesure.Ajouter(100, 10, S(1.1)));
    }

    [Fact]
    public void Pertes_isolees_ecran_immobile()
    {
        // Un petit paquet toutes les 2 secondes, un sur dix perdu.
        _mesure.Ajouter(0, 0, S(0));
        var taux = Enumerable.Range(1, 100).Select(i => _mesure.Ajouter((uint)i, i / 10, S(2 * i))).Where(t => t is not null).ToList();
        Assert.All(taux, t => Assert.InRange(t!.Value, 0, 0.1));
        Assert.Equal(5, taux.Count);
    }
}
