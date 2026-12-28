namespace Depano.Windows.Video;

/// <summary>
/// Taux de pertes sur assez de paquets pour être parlant : écran immobile, un seul paquet perdu
/// compterait sinon pour la moitié du trafic.
/// </summary>
public sealed class MesurePertes
{
    private const int PaquetsMinimum = 20;
    private static readonly TimeSpan DureeMinimum = TimeSpan.FromSeconds(1);

    private (uint Numero, int Perdus, TimeSpan Instant)? _debut;

    /// <summary>
    /// Ajoute un rapport : dernier numéro de paquet reçu et total des paquets perdus. Rend le taux,
    /// de 0 à 1, ou null tant que la période est trop courte.
    /// </summary>
    public double? Ajouter(uint numero, int perdus, TimeSpan instant)
    {
        if (_debut is not { } debut)
        {
            _debut = (numero, perdus, instant);
            return null;
        }
        var paquets = unchecked((int)(numero - debut.Numero));
        if (paquets < PaquetsMinimum || instant - debut.Instant < DureeMinimum) return null;
        _debut = (numero, perdus, instant);
        return Math.Clamp((double)(perdus - debut.Perdus) / paquets, 0, 1);
    }
}
