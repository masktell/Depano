namespace Depano.Linux;

/// <summary>Regroupe les mouvements de la molette en crans entiers, 120 par cran comme sous Windows.</summary>
internal sealed class Molette
{
    private const int Cran = 120;
    private int _reste;

    /// <summary>Crans à jouer, positifs vers le haut.</summary>
    public int Ajouter(int delta)
    {
        _reste += delta;
        var crans = _reste / Cran;
        _reste -= crans * Cran;
        return crans;
    }
}
