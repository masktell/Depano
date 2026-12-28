using Depano.Distance;
using Depano.Seance;

namespace Depano.Conduite;

/// <summary>
/// Étapes d'une séance vues du PC : code, demande au parent, prise en main. Une seule à la fois.
/// <paramref name="attendreAidant"/> obtient un code et rend la main une fois l'aidant vérifié ;
/// <paramref name="lancerAgent"/> dure le temps de la prise en main.
/// </summary>
internal sealed class Deroulement(
    Func<Action<string>, CancellationToken, Task<ILiaisonPair>> attendreAidant,
    Func<ILiaisonPair, Action<bool>, CancellationToken, Task<FinSeance>> lancerAgent, TimeProvider horloge)
{
    private const int DureeCode = 300;
    private const int DureeDemande = 60;
    private static readonly TimeSpan EnvoiFin = TimeSpan.FromSeconds(2);

    private sealed class Cycle
    {
        public readonly CancellationTokenSource Arret = new();
        public Etape Etape = Etape.Preparation;
        public int Demande;
        public readonly TaskCompletionSource<bool> Reponse = new(TaskCreationOptions.RunContinuationsAsynchronously);
        /// <summary>Raison d'un arrêt demandé, à afficher. Null si plus personne ne regarde.</summary>
        public MotifArret? Motif;
    }

    private readonly Lock _verrou = new();
    private Task _travail = Task.CompletedTask;
    private Cycle? _cycle;
    private int _demandes;

    public event Action<EtatInterface>? Change;

    public void Recevoir(DemandeInterface demande)
    {
        lock (_verrou)
        {
            switch (demande)
            {
                case DemanderCode when _cycle is null or { Etape: Etape.Preparation or Etape.Code }:
                    Arreter(null);
                    var cycle = _cycle = new Cycle();
                    _travail = Derouler(cycle, _travail);
                    break;
                case Accepter a when _cycle is { Etape: Etape.Demande } c && c.Demande == a.Numero:
                    c.Reponse.TrySetResult(true);
                    break;
                case Refuser r when _cycle is { Etape: Etape.Demande } c && c.Demande == r.Numero:
                    c.Reponse.TrySetResult(false);
                    break;
                case Conduite.Arreter:
                    Arreter(MotifArret.ArreteeSurLePc);
                    break;
            }
        }
    }

    /// <summary>Arrête tout. Terminée quand plus rien n'est en cours.</summary>
    public Task Fermer()
    {
        lock (_verrou)
        {
            Arreter(null);
            return _travail;
        }
    }

    public void SessionChangee()
    {
        lock (_verrou) Arreter(MotifArret.SessionChangee);
    }

    private void Arreter(MotifArret? motif)
    {
        if (_cycle is not { Arret.IsCancellationRequested: false } cycle) return;
        cycle.Motif = motif;
        _ = cycle.Arret.CancelAsync();
    }

    private async Task Derouler(Cycle cycle, Task precedent)
    {
        await Task.Yield();
        await precedent.ConfigureAwait(ConfigureAwaitOptions.SuppressThrowing);
        var arret = cycle.Arret.Token;
        LiaisonTamponnee? liaison = null;
        EtatInterface? fin = new(Etape.Accueil);
        try
        {
            Publier(cycle, new EtatInterface(Etape.Preparation));
            liaison = new LiaisonTamponnee(await attendreAidant(
                code => Publier(cycle, new EtatInterface(Etape.Code, code, DureeCode)), arret));
            switch (await DemanderAccord(cycle, liaison, arret))
            {
                case true:
                    Publier(cycle, new EtatInterface(Etape.EnCours));
                    var motif = await lancerAgent(liaison,
                        coupee => Publier(cycle, new EtatInterface(coupee ? Etape.Reconnexion : Etape.EnCours)), arret) switch
                    {
                        FinSeance.ArreteeParLeTelephone => MotifArret.ArreteeParLAidant,
                        FinSeance.ArreteeSurLePc => MotifArret.ArreteeSurLePc,
                        FinSeance.ConnexionPerdue => MotifArret.ConnexionPerdue,
                        _ => MotifArret.ConnexionImpossible,
                    };
                    fin = new EtatInterface(Etape.Fin, Motif: motif);
                    break;
                case null:
                    fin = new EtatInterface(Etape.Fin, Motif: MotifArret.AidantParti);
                    break;
            }
        }
        catch (OperationCanceledException) when (arret.IsCancellationRequested)
        {
        }
        catch (FinDuCodeException e)
        {
            fin = new EtatInterface(Etape.Fin, Motif: e.Motif switch
            {
                MotifFin.Expire => MotifArret.CodeExpire,
                MotifFin.TropDErreurs => MotifArret.TropDErreurs,
                MotifFin.ServeurRefuse => MotifArret.ServeurRefuse,
                _ => MotifArret.PasDeConnexion,
            });
        }
        catch (Exception)
        {
            fin = new EtatInterface(Etape.Fin, Motif: MotifArret.Erreur);
        }

        if (liaison is not null)
        {
            await Prevenir(liaison);
            await liaison.DisposeAsync();
        }
        lock (_verrou)
        {
            if (cycle.Arret.IsCancellationRequested)
                fin = cycle.Motif is { } motif ? new EtatInterface(Etape.Fin, Motif: motif) : null;
            if (_cycle != cycle) return;
            _cycle = null;
            if (fin is not null) Change?.Invoke(fin);
        }
    }

    /// <summary>Vrai ou faux selon le parent, faux sans réponse, null si l'aidant est parti.</summary>
    private async Task<bool?> DemanderAccord(Cycle cycle, LiaisonTamponnee liaison, CancellationToken arret)
    {
        lock (_verrou) cycle.Demande = ++_demandes;
        Publier(cycle, new EtatInterface(Etape.Demande, Reste: DureeDemande, Demande: cycle.Demande));
        using var delai = new CancellationTokenSource(TimeSpan.FromSeconds(DureeDemande), horloge);
        using var limite = CancellationTokenSource.CreateLinkedTokenSource(delai.Token, arret);
        try
        {
            await Task.WhenAny(cycle.Reponse.Task, liaison.Partie).WaitAsync(limite.Token);
        }
        catch (OperationCanceledException) when (!arret.IsCancellationRequested)
        {
            return false;
        }
        // Un aidant parti ne doit pas laisser un agent démarrer pour personne.
        if (liaison.Partie.IsCompleted) return null;
        return await cycle.Reponse.Task;
    }

    private void Publier(Cycle cycle, EtatInterface etat)
    {
        lock (_verrou)
        {
            if (_cycle != cycle || cycle.Arret.IsCancellationRequested) return;
            cycle.Etape = etat.Etape;
            Change?.Invoke(etat);
        }
    }

    /// <summary>Sans effet si l'aidant est à l'origine de la fin.</summary>
    private static async Task Prevenir(LiaisonTamponnee liaison)
    {
        if (liaison.Partie.IsCompleted) return;
        try
        {
            using var limite = new CancellationTokenSource(EnvoiFin);
            await liaison.Envoyer(new Fin(), limite.Token);
        }
        catch (Exception e) when (e is IOException or OperationCanceledException)
        {
        }
    }
}
