using Depano.Commun;
using System.Collections.Concurrent;
using Depano.Distance;
using Depano.Seance;
using Depano.Windows.Capture;
using Depano.Windows.Entrees;
using Microsoft.Extensions.Time.Testing;

namespace Depano.Conduite.Tests;

public class ConducteurTests : IAsyncLifetime
{
    private sealed class PassageFictif : IPassage
    {
        public int Demandes;
        public TaskCompletionSource<IAgentRelie?> Reponse = new(TaskCreationOptions.RunContinuationsAsynchronously);
        public Task<IAgentRelie?> Demander(nint fenetre, CancellationToken arret)
        {
            Demandes++;
            return Reponse.Task;
        }
    }

    private sealed class AgentFictif : IAgentRelie
    {
        public TaskCompletionSource<Depart> Depart { get; } = new(TaskCreationOptions.RunContinuationsAsynchronously);
        public TaskCompletionSource<FinSeance> Fin { get; } = new(TaskCreationOptions.RunContinuationsAsynchronously);
        public bool Congedie { get; private set; }
        public Task<FinSeance> Poursuivre(ILiaisonPair liaison, Depart depart, Action redemarrer, Action<bool> coupure, CancellationToken arret)
        {
            Depart.TrySetResult(depart);
            return Fin.Task.WaitAsync(arret);
        }
        public ValueTask DisposeAsync()
        {
            Congedie = true;
            return ValueTask.CompletedTask;
        }
    }

    private sealed class SansEcran : ICaptureEcran
    {
        public Zone Zone => default;
        public int Numero => 1;
        public int Total => 1;
        public void Choisir(int numero) { }
        public ImageEcran? Capturer(int attenteMs) { Thread.Sleep(attenteMs); return null; }
        public void Dispose() { }
    }

    private readonly PairFictif _pair = new();
    private readonly PassageFictif _passage = new();
    private readonly AgentFictif _agent = new();
    private readonly CancellationTokenSource _arret = new();
    private readonly ConcurrentQueue<Droits> _droits = new();
    private readonly Conducteur _conducteur;
    private Task<FinSeance> _seance = null!;

    public ConducteurTests()
    {
        _conducteur = new Conducteur(_passage, (liaison, depart) => new SeanceReprenable(liaison, () => new SansEcran(),
            new SortieWindows(), new FakeTimeProvider()) { Depart = depart }, () => { }, Droits.Normal);
        _conducteur.DroitsChanges += _droits.Enqueue;
    }

    public async Task InitializeAsync()
    {
        _pair.DuTelephone.Writer.TryWrite(new Relais([]));
        _seance = _conducteur.Executer(_pair, _arret.Token);
        await Attente.Que(() => _pair.VersTelephone.Any(m => m is Offre));
    }

    public async Task DisposeAsync()
    {
        await _arret.CancelAsync();
        await _seance.WaitAsync(TimeSpan.FromSeconds(10));
    }

    private int Fins => _pair.VersTelephone.Count(m => m is Fin);
    private Task<FinSeance> Finit() => _seance.WaitAsync(TimeSpan.FromSeconds(5));

    [Fact]
    public async Task Oui()
    {
        var passage = _conducteur.Elever(0);
        await Task.Delay(200);
        Assert.Equal(Droits.Demande, _conducteur.Droits);
        Assert.False(_agent.Depart.Task.IsCompleted);
        _passage.Reponse.SetResult(_agent);
        Assert.Equal(new Depart(2, 1, Reprise: true), await _agent.Depart.Task.WaitAsync(TimeSpan.FromSeconds(5)));
        await passage;
        Assert.Equal([Droits.Demande, Droits.Admin], _droits);
        Assert.Equal(0, Fins);
        _agent.Fin.SetResult(FinSeance.ArreteeParLeTelephone);
        Assert.Equal(FinSeance.ArreteeParLeTelephone, await Finit());
        Assert.True(_agent.Congedie);
        await _conducteur.Elever(0);
        Assert.Equal(1, _passage.Demandes);
    }

    [Fact]
    public async Task Non_puis_nouvelle_demande()
    {
        _passage.Reponse.SetResult(null);
        await _conducteur.Elever(0);
        Assert.Equal([Droits.Demande, Droits.Refuse], _droits);
        Assert.Equal(Droits.Refuse, _conducteur.Seance!.Droits);
        Assert.False(_seance.IsCompleted);
        _passage.Reponse = new();
        _passage.Reponse.SetResult(_agent);
        await _conducteur.Elever(0);
        await _agent.Depart.Task.WaitAsync(TimeSpan.FromSeconds(5));
    }

    [Fact]
    public async Task Deux_demandes()
    {
        _ = _conducteur.Elever(0);
        await _conducteur.Elever(0);
        Assert.Equal(1, _passage.Demandes);
    }

    [Fact]
    public async Task Lancement_en_echec()
    {
        _passage.Reponse.SetException(new IOException("essai"));
        await _conducteur.Elever(0);
        Assert.Equal(Droits.Echec, _conducteur.Droits);
        Assert.False(_seance.IsCompleted);
    }

    [Fact]
    public async Task Serveur_perdu()
    {
        // La première connexion doit être établie pour survivre au serveur : ici, on vérifie seulement le refus de céder.
        var passage = _conducteur.Elever(0);
        _pair.DuTelephone.Writer.TryComplete();
        await Task.Delay(200);
        _passage.Reponse.SetResult(_agent);
        await passage;
        Assert.False(_agent.Depart.Task.IsCompleted);
        Assert.True(_agent.Congedie);
        Assert.Equal(Droits.Echec, _conducteur.Droits);
    }

    [Fact]
    public async Task Arret_pendant_la_demande()
    {
        var passage = _conducteur.Elever(0);
        await _arret.CancelAsync();
        Assert.Equal(FinSeance.ArreteeSurLePc, await Finit());
        _passage.Reponse.SetResult(_agent);
        await passage;
        Assert.True(_agent.Congedie);
        Assert.False(_agent.Depart.Task.IsCompleted);
    }

    [Fact]
    public async Task Arret_pendant_la_partie_administrateur()
    {
        _passage.Reponse.SetResult(_agent);
        await _conducteur.Elever(0);
        await _agent.Depart.Task.WaitAsync(TimeSpan.FromSeconds(5));
        await _arret.CancelAsync();
        Assert.Equal(FinSeance.ArreteeSurLePc, await Finit());
        Assert.True(_agent.Congedie);
        Assert.Equal(1, Fins);
    }

    [Fact]
    public async Task Agent_disparu()
    {
        _passage.Reponse.SetResult(_agent);
        await _conducteur.Elever(0);
        await _agent.Depart.Task.WaitAsync(TimeSpan.FromSeconds(5));
        _agent.Fin.SetException(new IOException("essai"));
        Assert.Equal(FinSeance.ConnexionPerdue, await Finit());
        Assert.Equal(1, Fins);
    }
}
