using Depano.Windows.Entrees;

namespace Depano.Distance;

/// <summary>
/// Écarte les actions trop vieilles. Le canal garde celles faites pendant une coupure et les livre
/// d'un coup au retour, sur un écran qui a pu changer.
/// </summary>
internal sealed class Fraicheur
{
    private static readonly TimeSpan RetardMaximum = TimeSpan.FromSeconds(2);

    // Les deux horloges n'ont pas la même origine : le plus petit écart observé sert de référence.
    private TimeSpan _ecartMinimum = TimeSpan.MaxValue;

    public bool Accepter(ActionDistante action, TimeSpan reception)
    {
        if (action.Instant is not { } instant) return true;
        var ecart = reception - TimeSpan.FromMilliseconds(instant);
        if (ecart < _ecartMinimum) _ecartMinimum = ecart;
        // Un relâchement tardif vaut mieux qu'une touche restée enfoncée.
        return ecart - _ecartMinimum <= RetardMaximum || action is Bouton { Enfonce: false } or Touche { Enfoncee: false };
    }
}
