using Depano.Distance;
using Depano.Seance;

namespace Depano.Conduite;

/// <summary>
/// Conduit une prise en main, d'abord avec les droits du parent, puis par un agent administrateur s'il
/// l'accepte. Un objet sert à une seule séance.
/// </summary>
public sealed class Conducteur(IPassage passage, Func<ILiaisonPair, Depart, SeanceReprenable> creer, Action redemarrer, Droits droits)
{
    private static readonly TimeSpan EnvoiFin = TimeSpan.FromSeconds(2);
    private readonly Lock _verrou = new();
    private readonly CancellationTokenSource _finie = new();
    private readonly TaskCompletionSource<(IAgentRelie Agent, Depart Depart)> _releve =
        new(TaskCreationOptions.RunContinuationsAsynchronously);
    private SeanceReprenable? _seance;

    public Droits Droits { get; private set; } = droits;
    public event Action<Droits>? DroitsChanges;
    public event Action<bool>? Coupure;

    /// <summary>Séance conduite par ce programme, avant un passage en administrateur.</summary>
    public SeanceReprenable? Seance => _seance;

    /// <summary>Annuler une lecture ne doit pas fermer <paramref name="liaison"/>.</summary>
    public async Task<FinSeance> Executer(ILiaisonPair liaison, CancellationToken arret)
    {
        try
        {
            var seance = creer(liaison, new Depart());
            seance.Coupure += coupee => Coupure?.Invoke(coupee);
            seance.Droits = Droits;
            _seance = seance;
            var fin = await seance.Executer(arret);
            if (fin != FinSeance.Cedee) return fin;
            var (agent, depart) = await _releve.Task;
            await using (agent) return await Confier(agent, liaison, depart, arret);
        }
        finally
        {
            await _finie.CancelAsync();
        }
    }

    /// <summary>Terminée quand le parent a répondu. Sans effet si la demande est déjà faite ou acceptée.</summary>
    public async Task Elever(nint fenetre)
    {
        lock (_verrou)
        {
            if (_seance is null || _finie.IsCancellationRequested || Droits is Droits.Demande or Droits.Admin) return;
            Droits = Droits.Demande;
        }
        Changer(Droits.Demande);
        IAgentRelie? agent;
        try
        {
            agent = await passage.Demander(fenetre, _finie.Token);
        }
        catch (Exception e) when (e is IOException or OperationCanceledException or UnauthorizedAccessException or InvalidOperationException)
        {
            Changer(Droits.Echec);
            return;
        }
        if (agent is null)
        {
            Changer(Droits.Refuse);
            return;
        }
        // Sans le serveur, le téléphone ne pourrait pas être relié à l'agent.
        if (!_finie.IsCancellationRequested && _seance.PeutReprendre && await _seance.Ceder() is { } depart)
        {
            Changer(Droits.Admin);
            _releve.SetResult((agent, depart));
            return;
        }
        await agent.DisposeAsync();
        Changer(Droits.Echec);
    }

    private async Task<FinSeance> Confier(IAgentRelie agent, ILiaisonPair liaison, Depart depart, CancellationToken arret)
    {
        try
        {
            return await agent.Poursuivre(liaison, depart, redemarrer, coupee => Coupure?.Invoke(coupee), arret);
        }
        catch (Exception e) when (e is IOException or OperationCanceledException)
        {
            await PrevenirTelephone(liaison);
            return arret.IsCancellationRequested ? FinSeance.ArreteeSurLePc : FinSeance.ConnexionPerdue;
        }
    }

    private static async Task PrevenirTelephone(ILiaisonPair liaison)
    {
        try
        {
            using var limite = new CancellationTokenSource(EnvoiFin);
            await liaison.Envoyer(new Fin(), limite.Token);
        }
        catch (Exception e) when (e is IOException or OperationCanceledException)
        {
        }
    }

    private void Changer(Droits droits)
    {
        lock (_verrou) Droits = droits;
        if (_seance is { } seance) seance.Droits = droits;
        DroitsChanges?.Invoke(droits);
    }
}
