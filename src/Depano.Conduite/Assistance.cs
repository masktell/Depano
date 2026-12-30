using Depano.Seance;

namespace Depano.Conduite;

/// <summary>Tout ce que fait Dépano derrière sa fenêtre.</summary>
public sealed partial class Assistance
{
    private readonly Func<Reglages?> _reglages;
    private readonly Deroulement _deroulement;

    /// <summary>Appelé depuis n'importe quel fil.</summary>
    public event Action<EtatInterface>? Change
    {
        add => _deroulement.Change += value;
        remove => _deroulement.Change -= value;
    }

    public void Recevoir(DemandeInterface demande) => _deroulement.Recevoir(demande);

    public void SessionChangee() => _deroulement.SessionChangee();

    /// <summary>Terminée quand plus rien n'est en cours, agent compris.</summary>
    public Task Fermer() => _deroulement.Fermer();

    private async Task<ILiaisonPair> AttendreAidant(Action<string> afficher, CancellationToken arret)
    {
        var r = _reglages() ?? throw new InvalidOperationException("Réglages absents");
        var attente = new AttenteAidant(await LiaisonServeur.Ouvrir(r.Serveur, arret), r.MotDePasse,
            TimeProvider.System,
            (code, billet, arretRetour) => LiaisonServeur.Rejoindre(r.Serveur, code, billet, arretRetour), r.Serveur);
        return await attente.Attendre(afficher, arret);
    }
}
