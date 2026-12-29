using System.IO.Pipes;
using Depano.Distance;
using Depano.Seance;

namespace Depano.Conduite.Tests;

public class TubesTests : IAsyncLifetime
{
    private readonly AnonymousPipeServerStream _versAgent = new(PipeDirection.Out);
    private readonly AnonymousPipeServerStream _versService = new(PipeDirection.Out);
    private readonly PairFictif _pair = new();
    private readonly List<string> _demandes = [];
    private readonly CancellationTokenSource _arret = new();
    private LiaisonAgent _agent = null!;
    private Task<FinSeance> _pont = null!;

    public Task InitializeAsync()
    {
        _agent = new LiaisonAgent(new AnonymousPipeClientStream(PipeDirection.In, _versAgent.ClientSafePipeHandle), _versService);
        _pont = new PontAgent(new AnonymousPipeClientStream(PipeDirection.In, _versService.ClientSafePipeHandle), _versAgent)
        {
            Redemarrer = () => _demandes.Add("redemarrer"),
            Coupure = c => _demandes.Add($"coupure {c}"),
        }.Executer(_pair, new Depart(4, 2, Reprise: true), _arret.Token);
        return Task.CompletedTask;
    }

    public Task DisposeAsync()
    {
        _versAgent.Dispose();
        _versService.Dispose();
        return Task.CompletedTask;
    }

    private Task<MessageRecu?> Recevoir() => _agent.Recevoir(default).WaitAsync(TimeSpan.FromSeconds(5));

    [Fact]
    public async Task Aller_retour_liaison_agent()
    {
        MessageRecu[] messages =
        [
            new Reponse("v=0\r\nété", 2), new Candidat("c", null, 1, 2), new Candidat("c", "0", 0, 2), new Reprendre(2),
            new Retablie(), new Fin(),
        ];
        foreach (var m in messages)
        {
            _pair.DuTelephone.Writer.TryWrite(m);
            Assert.Equal(m, await Recevoir());
        }
        _pair.DuTelephone.Writer.TryWrite(new Relais([new ServeurIce(["turn:a", "turns:b"], "u", "p"), new ServeurIce(["stun:c"], null, null)],
            new Secours(new Uri("wss://depano.test/dossier/secours/pc/123456"), "abc")));
        var relais = Assert.IsType<Relais>(await Recevoir());
        Assert.Equal(new Secours(new Uri("wss://depano.test/dossier/secours/pc/123456"), "abc"), relais.Secours);
        var serveurs = relais.Serveurs;
        Assert.Equal(["turn:a", "turns:b"], serveurs[0].Urls);
        Assert.Equal(("u", "p", null), (serveurs[0].Utilisateur, serveurs[0].MotDePasse, serveurs[1].Utilisateur));

        MessageRecu[] envoyes = [new Offre(new string('é', 5000), 2), new Candidat("c", "0", 0, 2), new DemanderRelais(), new Fin()];
        foreach (var m in envoyes) await _agent.Envoyer(m, default);
        Assert.Equal(envoyes, _pair.VersTelephone);
    }

    [Fact]
    public async Task Depart_transmis_a_l_agent() =>
        Assert.Equal(new Depart(4, 2, Reprise: true), await _agent.Depart.WaitAsync(TimeSpan.FromSeconds(5)));

    [Fact]
    public async Task Envoi_pendant_une_coupure()
    {
        _pair.Coupee = true;
        await Assert.ThrowsAsync<IOException>(() => _agent.Envoyer(new DemanderRelais(), default));
        _pair.Coupee = false;
        await _agent.Envoyer(new DemanderRelais(), default);
    }

    [Fact]
    public async Task Liaison_perdue_signalee_a_l_agent()
    {
        _pair.DuTelephone.Writer.TryComplete();
        Assert.Null(await Recevoir());
        await _agent.Finir(FinSeance.ConnexionPerdue);
        Assert.Equal(FinSeance.ConnexionPerdue, await _pont.WaitAsync(TimeSpan.FromSeconds(5)));
    }

    [Fact]
    public async Task Demandes_de_l_agent()
    {
        await _agent.SignalerCoupure(true);
        await _agent.Signaler("redemarrer");
        await _agent.Finir(FinSeance.ArreteeParLeTelephone);
        Assert.Equal(FinSeance.ArreteeParLeTelephone, await _pont.WaitAsync(TimeSpan.FromSeconds(5)));
        Assert.Equal(["coupure True", "redemarrer"], _demandes);
    }

    [Theory]
    [InlineData("pas du JSON")]
    [InlineData("""{"k":"autre"}""")]
    [InlineData("""{"k":"fini","f":"99"}""")]
    [InlineData("""{"k":"fini","f":"Cedee"}""")]
    public async Task Message_illisible_de_l_agent(string message)
    {
        _versService.Write(System.Text.Encoding.UTF8.GetBytes(message + "\n"));
        await Assert.ThrowsAsync<IOException>(() => _pont.WaitAsync(TimeSpan.FromSeconds(5)));
    }

    [Fact]
    public async Task Agent_disparu()
    {
        _versService.Dispose();
        await Assert.ThrowsAsync<IOException>(() => _pont.WaitAsync(TimeSpan.FromSeconds(5)));
    }

    [Fact]
    public async Task Service_disparu()
    {
        await _arret.CancelAsync();
        await Assert.ThrowsAnyAsync<OperationCanceledException>(() => _pont.WaitAsync(TimeSpan.FromSeconds(5)));
        _versAgent.Dispose();
        await _agent.EntreeFermee.WaitAsync(TimeSpan.FromSeconds(5));
        Assert.Null(await Recevoir());
        await Assert.ThrowsAsync<IOException>(() => _agent.Envoyer(new Fin(), default).WaitAsync(TimeSpan.FromSeconds(5)));
    }
}
