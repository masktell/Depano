using Depano.Commun;
using Depano.Windows.Video;

namespace Depano.Windows.Tests.Video;

public class DebitAdaptatifTests
{
    private static readonly TimeSpan Rapide = TimeSpan.FromMilliseconds(50);
    private readonly DebitAdaptatif _debit = new();

    private void Rapports(int nombre, double pertes, TimeSpan? allerRetour = null)
    {
        for (var i = 0; i < nombre; i++) _debit.Rapport(pertes, allerRetour ?? Rapide);
    }

    private void Descendre(int debit)
    {
        while (_debit.Debit > debit) Rapports(1, 0.2);
    }

    [Fact]
    public void Depart() =>
        Assert.Equal((1_500_000, 20, 1.0), (_debit.Debit, _debit.ImagesParSeconde, _debit.Echelle));

    [Fact]
    public void Sans_perte()
    {
        Rapports(1, 0);
        Assert.Equal(1_620_000, _debit.Debit);
        Rapports(50, 0.01);
        Assert.Equal(4_000_000, _debit.Debit);
    }

    [Theory, InlineData(0.02), InlineData(0.1)]
    public void Pertes_entre_2_et_10_pour_cent(double pertes)
    {
        Rapports(5, pertes);
        Assert.Equal(1_500_000, _debit.Debit);
    }

    [Fact]
    public void Pertes_au_dela_de_10_pour_cent()
    {
        Rapports(1, 0.11);
        Assert.Equal(1_050_000, _debit.Debit);
        Rapports(50, 1);
        Assert.Equal(300_000, _debit.Debit);
    }

    [Theory]
    [InlineData(100, 350, 1_275_000)]
    [InlineData(100, 290, 1_620_000)] // plus du double, mais encore court
    [InlineData(200, 350, 1_620_000)] // long, mais pas le double
    public void Attente_qui_s_allonge(int minimum, int allerRetour, int attendu)
    {
        Rapports(1, 0.05, TimeSpan.FromMilliseconds(minimum));
        Rapports(1, 0, TimeSpan.FromMilliseconds(allerRetour));
        Assert.Equal(attendu, _debit.Debit);
    }

    [Fact]
    public void Cadence_avant_resolution()
    {
        Descendre(999_999);
        Assert.Equal((10, 1.0), (_debit.ImagesParSeconde, _debit.Echelle));
        Descendre(499_999);
        Assert.Equal((5, 1.0), (_debit.ImagesParSeconde, _debit.Echelle));
    }

    [Fact]
    public void Resolution_en_dernier_recours()
    {
        Descendre(300_000);
        Rapports(3, 0.2);
        Assert.Equal(1, _debit.Echelle);
        Rapports(1, 0.2);
        Assert.Equal(0.5, _debit.Echelle);

        while (_debit.Debit <= 800_000) Rapports(1, 0);
        Rapports(3, 0.05);
        Assert.Equal(0.5, _debit.Echelle);
        Rapports(1, 0.05);
        Assert.Equal(1, _debit.Echelle);
    }

    [Fact]
    public void Retour_interrompu()
    {
        Descendre(300_000);
        Rapports(3, 0.2);
        Rapports(1, 0);
        Rapports(1, 0.2);
        Assert.Equal(1, _debit.Echelle); // le compte est reparti de zéro
    }
}
