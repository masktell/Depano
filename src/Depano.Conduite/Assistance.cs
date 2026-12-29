using System.Diagnostics;
using Depano.Distance;
using Depano.Seance;
using Depano.Windows.Capture;
using Depano.Windows.Entrees;

namespace Depano.Conduite;

/// <summary>Tout ce que fait Dépano derrière sa fenêtre.</summary>
public sealed class Assistance
{
    private readonly Func<Reglages?> _reglages;
    private readonly Deroulement _deroulement;
    private readonly Func<bool, nint> _montrer;

    /// <summary>
    /// <paramref name="reglages"/> est lu à chaque nouveau code. <paramref name="montrer"/> place la fenêtre
    /// devant les autres avant la question de Windows, qui resterait sinon dans la barre des tâches, puis la réduit.
    /// </summary>
    public Assistance(Func<Reglages?> reglages, Func<bool, nint> montrer)
    {
        (_reglages, _montrer) = (reglages, montrer);
        _deroulement = new Deroulement(AttendreAidant, Conduire, TimeProvider.System);
    }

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

    private async Task<FinSeance> Conduire(ILiaisonPair liaison, Action<bool> coupure, CancellationToken arret)
    {
        void Redemarrer() => _ = Task.Run(RedemarrerPc);
        Conducteur? conducteur = null;
        void Elever() => _ = Task.Run(() => EleverDevant(conducteur!));
        conducteur = new Conducteur(new Passage(), (l, depart) => new SeanceReprenable(l, () => new CaptureEcran(),
            new SortieWindows(Elever, Redemarrer), TimeProvider.System) { Depart = depart }, Redemarrer,
            Environment.IsPrivilegedProcess ? Droits.Admin : Droits.Normal);
        conducteur.Coupure += coupure;
        return await conducteur.Executer(liaison, arret);
    }

    private async Task EleverDevant(Conducteur conducteur)
    {
        if (conducteur.Droits is Droits.Demande or Droits.Admin) return;
        await conducteur.Elever(_montrer(true));
        _montrer(false);
    }

    /// <summary>La séance s'arrête d'abord, pour que le téléphone soit prévenu.</summary>
    private async Task RedemarrerPc()
    {
        await Fermer();
        Process.Start(new ProcessStartInfo(Path.Combine(Environment.SystemDirectory, "shutdown.exe"), ["/r", "/t", "0"])
        {
            CreateNoWindow = true,
        })?.Dispose();
    }
}
