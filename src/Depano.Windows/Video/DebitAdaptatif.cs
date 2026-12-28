namespace Depano.Windows.Video;

/// <summary>
/// Choisit le débit selon les rapports du téléphone. La cadence baisse avant la résolution :
/// un texte net compte plus qu'un mouvement fluide.
/// </summary>
public sealed class DebitAdaptatif
{
    private const int Minimum = 300_000;
    private const int Maximum = 4_000_000;
    private const int RetourPleineResolution = 800_000;
    private const int RapportsAvantChangement = 5;
    private static readonly TimeSpan AttenteGenante = TimeSpan.FromMilliseconds(300);

    private TimeSpan _plusCourt = TimeSpan.MaxValue;
    private int _rapportsDeSuite;

    public int Debit { get; private set; } = 1_500_000;
    public double Echelle { get; private set; } = 1;
    public int ImagesParSeconde => Debit switch { < 500_000 => 5, < 1_000_000 => 10, _ => 20 };

    /// <summary><paramref name="pertes"/> va de 0 à 1.</summary>
    public void Rapport(double pertes, TimeSpan allerRetour)
    {
        if (allerRetour < _plusCourt) _plusCourt = allerRetour;
        // Une attente qui s'allonge annonce un réseau qui se remplit, avant même les pertes.
        var encombre = allerRetour > AttenteGenante && allerRetour > 2 * _plusCourt;
        var facteur = pertes > 0.1 ? 0.7 : encombre ? 0.85 : pertes >= 0.02 ? 1 : 1.08;
        Debit = Math.Clamp((int)Math.Round(Debit * facteur), Minimum, Maximum);
        ChoisirEchelle();
    }

    private void ChoisirEchelle()
    {
        var changer = Echelle == 1 ? Debit == Minimum : Debit > RetourPleineResolution;
        _rapportsDeSuite = changer ? _rapportsDeSuite + 1 : 0;
        if (_rapportsDeSuite < RapportsAvantChangement) return;
        Echelle = Echelle == 1 ? 0.5 : 1;
        _rapportsDeSuite = 0;
    }
}
