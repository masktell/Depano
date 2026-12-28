using System.Text;
using System.Text.Json.Nodes;
using Microsoft.Extensions.Time.Testing;

namespace Depano.Seance.Tests;

public class AttenteAidantTests
{
    private const string Code = "482915";
    private static readonly TimeSpan Delai = TimeSpan.FromSeconds(20);

    private readonly MotDePasseAidant _motDePasse = new([.. Enumerable.Range(0, 16).Select(i => (byte)i)], new byte[32]);
    private readonly MotDePasseAidant _autre = new(new byte[16], [.. Enumerable.Repeat((byte)1, 32)]);
    private readonly LiaisonFictive _liaison = new();
    private readonly FakeTimeProvider _horloge = new();
    private readonly TaskCompletionSource<string> _codeAffiche = new();

    private async Task<Task<LiaisonReprenable>> Demarrer()
    {
        var attente = new AttenteAidant(_liaison, _motDePasse, _horloge)
            .Attendre(_codeAffiche.SetResult, CancellationToken.None);
        _liaison.Donner($$"""{"t":"code","code":"{{Code}}","duree":300}""");
        Assert.Equal(Code, await _codeAffiche.Task.WaitAsync(Delai));
        return attente;
    }

    private async Task Arriver(int reste = 3)
    {
        _liaison.Donner("""{"t":"arrivee"}""");
        var sel = await _liaison.PairDuPc();
        Assert.Equal("sel", (string?)sel["e"]);
        Assert.Equal(_motDePasse.Sel, Convert.FromBase64String((string)sel["sel"]!));
        Assert.Equal(reste, (int)sel["reste"]!);
    }

    /// <summary>Joue le téléphone jusqu'à l'envoi de sa confirmation.</summary>
    private async Task<Verification> JouerTelephone(MotDePasseAidant motDePasse)
    {
        var v = new Verification(Verification.Aidant, Verification.Pc, motDePasse.Secret(Code));
        _liaison.DonnerPair(v.Tour1());
        v.RecevoirTour1((await _liaison.PairDuPc()).ToJsonString());
        _liaison.DonnerPair(v.Tour2());
        v.RecevoirTour2((await _liaison.PairDuPc()).ToJsonString());
        Assert.True(_liaison.RienDuPc);
        _liaison.DonnerPair(v.Tour3());
        return v;
    }

    private async Task AttendreRefus(int reste)
    {
        var refus = await _liaison.PairDuPc();
        Assert.Equal("refus", (string?)refus["e"]);
        Assert.Equal(reste, (int)refus["reste"]!);
    }

    private static async Task Finit(MotifFin motif, Task<LiaisonReprenable> attente) =>
        Assert.Equal(motif, (await Assert.ThrowsAsync<FinDuCodeException>(() => attente.WaitAsync(Delai))).Motif);

    [Fact]
    public async Task Verification_reussie()
    {
        var attente = await Demarrer();
        await Arriver();
        var v = await JouerTelephone(_motDePasse);
        v.RecevoirTour3((await _liaison.PairDuPc()).ToJsonString());
        Assert.Equal("verifie", (string?)(await _liaison.MessageDuPc())["t"]);
        var liaison = await attente.WaitAsync(Delai);
        Assert.True(_liaison.RienDuPc);

        var canal = new CanalChiffre(v.CleCommune(), cotePc: false);
        await liaison.Envoyer(new Offre("Été"), CancellationToken.None);
        var recu = await _liaison.PairDuPc();
        Assert.Equal("c", (string?)recu["e"]);
        Assert.Equal("""{"k":"offre","sdp":"Été","n":1}""", Encoding.UTF8.GetString(canal.Dechiffrer((string)recu["d"]!)));

        _liaison.DonnerPair($$"""{"e":"c","d":"{{canal.Chiffrer("""{"k":"reponse","sdp":"Ça va","n":1}"""u8.ToArray())}}"}""");
        Assert.Equal(new Reponse("Ça va"), await liaison.Recevoir(CancellationToken.None).WaitAsync(Delai));
    }

    [Fact]
    public async Task Mot_de_passe_errone_puis_correct()
    {
        var attente = await Demarrer();
        await Arriver();
        await JouerTelephone(_autre);
        await AttendreRefus(2);
        await JouerTelephone(_autre);
        await AttendreRefus(1);
        var v = await JouerTelephone(_motDePasse);
        v.RecevoirTour3((await _liaison.PairDuPc()).ToJsonString());
        await attente.WaitAsync(Delai);
    }

    [Fact]
    public async Task Troisieme_erreur()
    {
        var attente = await Demarrer();
        await Arriver();
        foreach (var reste in new[] { 2, 1, 0 })
        {
            await JouerTelephone(_autre);
            await AttendreRefus(reste);
        }
        await Finit(MotifFin.TropDErreurs, attente);
        Assert.True(_liaison.Fermee);
    }

    [Fact]
    public async Task Erreurs_conservees_apres_un_depart()
    {
        await Demarrer();
        await Arriver();
        await JouerTelephone(_autre);
        await AttendreRefus(2);
        _liaison.Donner("""{"t":"depart"}""");
        await Arriver(reste: 2);
    }

    [Theory]
    [InlineData("""{"e":"tour1"}""")]
    [InlineData("""{"e":"tour3","t":"1"}""")]
    [InlineData("""{"e":5}""")]
    [InlineData("{}")]
    [InlineData("""{"e":"tour1","e":"tour1"}""")]
    [InlineData("""{"e":"\ud800"}""")]
    [InlineData("""{"e":"tour1","x":"\ud800"}""")]
    [InlineData("""{"\ud800":1}""")]
    public async Task Message_invalide_compte_comme_erreur(string message)
    {
        await Demarrer();
        await Arriver();
        _liaison.DonnerPair(message);
        await AttendreRefus(2);
    }

    [Fact]
    public async Task Message_du_serveur_illisible_ignore()
    {
        await Demarrer();
        _liaison.Donner("""{"t":"\ud800"}""");
        _liaison.Donner("[]");
        await Arriver();
    }

    [Fact]
    public async Task Depart_avant_confirmation()
    {
        await Demarrer();
        await Arriver();
        _liaison.DonnerPair(new Verification(Verification.Aidant, Verification.Pc, _motDePasse.Secret(Code)).Tour1());
        await _liaison.PairDuPc();
        _liaison.Donner("""{"t":"depart"}""");
        await Arriver(reste: 3);
        await JouerTelephone(_motDePasse);
        Assert.Equal("tour3", (string?)(await _liaison.PairDuPc())["e"]);
    }

    [Fact]
    public async Task Code_expire_malgre_le_serveur()
    {
        var attente = await Demarrer();
        await Arriver();
        _horloge.Advance(TimeSpan.FromMinutes(5));
        await Finit(MotifFin.Expire, attente);
        Assert.True(_liaison.Fermee);
    }

    [Fact]
    public async Task Liaison_coupee()
    {
        var attente = await Demarrer();
        _liaison.Couper();
        await Finit(MotifFin.ServeurInjoignable, attente);
    }

    [Theory]
    [InlineData("pas du json")]
    [InlineData("""{"t":"code","code":"12"}""")]
    [InlineData("""{"t":"code"}""")]
    public async Task Reponse_du_serveur_illisible(string message)
    {
        var attente = new AttenteAidant(_liaison, _motDePasse, _horloge)
            .Attendre(_codeAffiche.SetResult, CancellationToken.None);
        _liaison.Donner(message);
        await Finit(MotifFin.ServeurInjoignable, attente);
        Assert.False(_codeAffiche.Task.IsCompleted);
    }

    [Fact]
    public async Task Serveur_muet()
    {
        var attente = new AttenteAidant(_liaison, _motDePasse, _horloge)
            .Attendre(_codeAffiche.SetResult, CancellationToken.None);
        _horloge.Advance(TimeSpan.FromSeconds(30));
        await Finit(MotifFin.ServeurInjoignable, attente);
    }

    [Fact]
    public async Task Arret_demande()
    {
        using var arret = new CancellationTokenSource();
        var attente = new AttenteAidant(_liaison, _motDePasse, _horloge).Attendre(_ => { }, arret.Token);
        arret.Cancel();
        await Assert.ThrowsAnyAsync<OperationCanceledException>(() => attente.WaitAsync(Delai));
        Assert.True(_liaison.Fermee);
    }
}
