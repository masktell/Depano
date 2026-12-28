using System.Collections.Concurrent;
using System.Threading.Channels;
using Depano.Distance;
using Depano.Seance;
using Microsoft.Extensions.Time.Testing;

namespace Depano.Conduite.Tests;

/// <summary>Liaison dont le test joue le téléphone.</summary>
internal sealed class PairFictif : ILiaisonPair
{
    public Channel<MessageRecu> DuTelephone { get; } = Channel.CreateUnbounded<MessageRecu>();
    public ConcurrentQueue<MessageRecu> VersTelephone { get; } = new();
    public bool Coupee { get; set; }
    public bool Liberee { get; private set; }

    public Task Envoyer(MessageRecu message, CancellationToken arret)
    {
        if (Coupee || Liberee) throw new IOException("Liaison coupée");
        VersTelephone.Enqueue(message);
        return Task.CompletedTask;
    }

    public async Task<MessageRecu?> Recevoir(CancellationToken arret) =>
        await DuTelephone.Reader.WaitToReadAsync(arret) ? await DuTelephone.Reader.ReadAsync(arret) : null;

    public ValueTask DisposeAsync()
    {
        Liberee = true;
        DuTelephone.Writer.TryComplete();
        return ValueTask.CompletedTask;
    }
}

internal static class Attente
{
    public static async Task Que(Func<bool> condition, int secondes = 10)
    {
        for (var limite = DateTime.UtcNow.AddSeconds(secondes); !condition(); await Task.Delay(5))
            if (DateTime.UtcNow > limite) throw new TimeoutException("Condition non remplie");
    }
}

public class DeroulementTests
{
    private sealed class Attendu
    {
        public required Action<string> Afficher { get; init; }
        public required CancellationToken Arret { get; init; }
        public TaskCompletionSource<ILiaisonPair> Aidant { get; } = new(TaskCreationOptions.RunContinuationsAsynchronously);
        public PairFictif Pair { get; } = new();
    }

    private sealed class AgentFictif
    {
        public required ILiaisonPair Liaison { get; init; }
        public required Action<bool> Coupure { get; init; }
        public required CancellationToken Arret { get; init; }
        public TaskCompletionSource<FinSeance> Fin { get; } = new(TaskCreationOptions.RunContinuationsAsynchronously);
    }

    private readonly FakeTimeProvider _horloge = new();
    private readonly List<Attendu> _attentes = [];
    private readonly List<AgentFictif> _agents = [];
    private readonly ConcurrentQueue<EtatInterface> _etats = new();
    private readonly Deroulement _deroulement;

    public DeroulementTests()
    {
        _deroulement = new Deroulement(
            async (afficher, arret) =>
            {
                var a = new Attendu { Afficher = afficher, Arret = arret };
                lock (_attentes) _attentes.Add(a);
                return await a.Aidant.Task.WaitAsync(arret);
            },
            async (liaison, coupure, arret) =>
            {
                var a = new AgentFictif { Liaison = liaison, Coupure = coupure, Arret = arret };
                lock (_agents) _agents.Add(a);
                return await a.Fin.Task.WaitAsync(arret);
            }, _horloge);
        _deroulement.Change += _etats.Enqueue;
    }

    private Etape[] Etapes => [.. _etats.Select(e => e.Etape)];
    private EtatInterface Dernier => _etats.Last();
    private Task Arriver(Etape etape) => Attente.Que(() => !_etats.IsEmpty && Dernier.Etape == etape);

    private async Task<Attendu> AfficherCode()
    {
        var deja = _attentes.Count;
        _deroulement.Recevoir(new DemanderCode());
        await Attente.Que(() => _attentes.Count > deja);
        _attentes[^1].Afficher("482915");
        await Arriver(Etape.Code);
        return _attentes[^1];
    }

    private async Task<PairFictif> Demander()
    {
        var a = await AfficherCode();
        a.Aidant.SetResult(a.Pair);
        await Arriver(Etape.Demande);
        return a.Pair;
    }

    private async Task<(PairFictif, AgentFictif)> Accepter()
    {
        var pair = await Demander();
        _deroulement.Recevoir(new Accepter(Dernier.Demande!.Value));
        await Attente.Que(() => _agents.Count > 0);
        await Arriver(Etape.EnCours);
        return (pair, _agents[0]);
    }

    private async Task Finit(MotifArret motif)
    {
        await Arriver(Etape.Fin);
        Assert.Equal(motif, Dernier.Motif);
    }

    [Fact]
    public async Task Aucun_contact_sans_demande()
    {
        _deroulement.Recevoir(new Accepter(1));
        _deroulement.Recevoir(new Arreter());
        await Task.Delay(100);
        Assert.Empty(_attentes);
        Assert.Empty(_etats);
    }

    [Fact]
    public async Task Sequence_normale()
    {
        var pair = await Demander();
        Assert.Equal(60, Dernier.Reste);
        Assert.Equal(("482915", 300), (_etats.Single(e => e.Etape == Etape.Code).Code, _etats.Single(e => e.Etape == Etape.Code).Reste));
        await Task.Delay(100);
        Assert.Empty(_agents);
        _deroulement.Recevoir(new Accepter(Dernier.Demande!.Value));
        await Attente.Que(() => _agents.Count == 1);
        _agents[0].Fin.SetResult(FinSeance.ArreteeParLeTelephone);
        await Finit(MotifArret.ArreteeParLAidant);
        Assert.Equal([Etape.Preparation, Etape.Code, Etape.Demande, Etape.EnCours, Etape.Fin], Etapes);
        Assert.True(pair.Liberee);
    }

    [Fact]
    public async Task Messages_recus_pendant_la_demande_transmis_a_l_agent()
    {
        var pair = await Demander();
        var relais = new Relais([]);
        pair.DuTelephone.Writer.TryWrite(relais);
        await Task.Delay(50);
        _deroulement.Recevoir(new Accepter(Dernier.Demande!.Value));
        await Attente.Que(() => _agents.Count == 1);
        Assert.Same(relais, await _agents[0].Liaison.Recevoir(default).WaitAsync(TimeSpan.FromSeconds(5)));
        await _agents[0].Liaison.Envoyer(new Offre("x"), default);
        Assert.Equal([new Offre("x")], pair.VersTelephone);
    }

    [Fact]
    public async Task Sans_reponse_60_secondes()
    {
        var pair = await Demander();
        _horloge.Advance(TimeSpan.FromSeconds(59));
        await Task.Delay(50);
        Assert.Equal(Etape.Demande, Dernier.Etape);
        _horloge.Advance(TimeSpan.FromSeconds(1));
        await Arriver(Etape.Accueil);
        Assert.Equal([new Fin()], pair.VersTelephone);
        await Attente.Que(() => pair.Liberee);
        Assert.Empty(_agents);
    }

    [Fact]
    public async Task Refus()
    {
        var pair = await Demander();
        _deroulement.Recevoir(new Refuser(Dernier.Demande!.Value));
        await Arriver(Etape.Accueil);
        Assert.Equal([new Fin()], pair.VersTelephone);
        Assert.Empty(_agents);
    }

    [Fact]
    public async Task Accord_perime()
    {
        await Demander();
        var ancien = Dernier.Demande!.Value;
        _deroulement.Recevoir(new Refuser(ancien));
        await Arriver(Etape.Accueil);
        await Demander();
        Assert.NotEqual(ancien, Dernier.Demande);
        _deroulement.Recevoir(new Accepter(ancien));
        await Task.Delay(100);
        Assert.Empty(_agents);
        Assert.Equal(Etape.Demande, Dernier.Etape);
    }

    [Fact]
    public async Task Double_accord()
    {
        await Demander();
        var numero = Dernier.Demande!.Value;
        for (var i = 0; i < 3; i++) _deroulement.Recevoir(new Accepter(numero));
        _deroulement.Recevoir(new Refuser(numero));
        await Arriver(Etape.EnCours);
        _deroulement.Recevoir(new Accepter(numero));
        await Task.Delay(100);
        Assert.Single(_agents);
        Assert.Equal(Etape.EnCours, Dernier.Etape);
    }

    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public async Task Telephone_parti_pendant_la_demande(bool previent)
    {
        var pair = await Demander();
        if (previent) pair.DuTelephone.Writer.TryWrite(new Fin());
        else pair.DuTelephone.Writer.TryComplete();
        await Finit(MotifArret.AidantParti);
        Assert.Empty(_agents);
    }

    [Fact]
    public async Task Nouveau_code()
    {
        var premier = await AfficherCode();
        _deroulement.Recevoir(new DemanderCode());
        await Attente.Que(() => _attentes.Count == 2);
        Assert.True(premier.Arret.IsCancellationRequested);
        premier.Afficher("111111"); // trop tard
        _attentes[1].Afficher("222222");
        await Attente.Que(() => Dernier.Code == "222222");
        Assert.DoesNotContain(_etats, e => e.Code == "111111" || e.Etape == Etape.Fin);
    }

    [Fact]
    public async Task Nouveau_code_sans_effet_pendant_une_seance()
    {
        var (_, agent) = await Accepter();
        _deroulement.Recevoir(new DemanderCode());
        await Task.Delay(100);
        Assert.Single(_attentes);
        Assert.False(agent.Arret.IsCancellationRequested);
    }

    [Fact]
    public async Task Fenetre_fermee_pendant_le_code()
    {
        var a = await AfficherCode();
        await _deroulement.Fermer().WaitAsync(TimeSpan.FromSeconds(5));
        Assert.True(a.Arret.IsCancellationRequested);
    }

    [Fact]
    public async Task Fenetre_fermee_pendant_la_demande()
    {
        var pair = await Demander();
        await _deroulement.Fermer().WaitAsync(TimeSpan.FromSeconds(5));
        Assert.True(pair.Liberee);
        Assert.Equal([new Fin()], pair.VersTelephone);
    }

    [Fact]
    public async Task Fenetre_fermee_pendant_la_seance()
    {
        var (pair, agent) = await Accepter();
        await _deroulement.Fermer().WaitAsync(TimeSpan.FromSeconds(5));
        Assert.True(pair.Liberee);
        Assert.True(agent.Arret.IsCancellationRequested);
        Assert.Equal([new Fin()], pair.VersTelephone);
    }

    [Fact]
    public async Task Arret_par_le_parent()
    {
        var (pair, _) = await Accepter();
        _deroulement.Recevoir(new Arreter());
        await Finit(MotifArret.ArreteeSurLePc);
        Assert.Equal([new Fin()], pair.VersTelephone);
    }

    [Fact]
    public async Task Agent_disparu()
    {
        var (pair, agent) = await Accepter();
        agent.Fin.SetException(new IOException("agent disparu"));
        await Finit(MotifArret.Erreur);
        Assert.Equal([new Fin()], pair.VersTelephone);
    }

    [Fact]
    public async Task Session_changee()
    {
        await Accepter();
        _deroulement.SessionChangee();
        await Finit(MotifArret.SessionChangee);
    }

    [Fact]
    public async Task Coupure_affichee()
    {
        var (_, agent) = await Accepter();
        agent.Coupure(true);
        Assert.Equal(Etape.Reconnexion, Dernier.Etape);
        agent.Coupure(false);
        Assert.Equal(Etape.EnCours, Dernier.Etape);
    }

    [Theory]
    [InlineData(MotifFin.Expire, MotifArret.CodeExpire)]
    [InlineData(MotifFin.TropDErreurs, MotifArret.TropDErreurs)]
    [InlineData(MotifFin.ServeurRefuse, MotifArret.ServeurRefuse)]
    [InlineData(MotifFin.ServeurInjoignable, MotifArret.PasDeConnexion)]
    public async Task Motifs_de_fin_du_code(MotifFin motif, MotifArret attendu)
    {
        (await AfficherCode()).Aidant.SetException(new FinDuCodeException(motif));
        await Finit(attendu);
    }

    [Theory]
    [InlineData(FinSeance.ConnexionPerdue, MotifArret.ConnexionPerdue)]
    [InlineData(FinSeance.ConnexionImpossible, MotifArret.ConnexionImpossible)]
    public async Task Motifs_de_fin_de_seance(FinSeance fin, MotifArret attendu)
    {
        var (_, agent) = await Accepter();
        agent.Fin.SetResult(fin);
        await Finit(attendu);
    }
}
