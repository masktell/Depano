using System.Text;

namespace Depano.Seance.Tests;

public class NegociationTests
{
    private static readonly byte[] Cle = [.. Enumerable.Range(0, 32).Select(i => (byte)i)];
    private readonly LiaisonFictive _liaison = new();
    private readonly CanalChiffre _telephone = new(Cle, cotePc: false);
    private readonly LiaisonReprenable _verifiee;

    public NegociationTests() => _verifiee = new LiaisonReprenable(_liaison, Cle, cotePc: true,
        secours: new Uri("wss://depano.test/secours/pc/123456"));

    private void DonnerChiffre(string clair) =>
        _liaison.DonnerPair($$"""{"e":"c","d":"{{_telephone.Chiffrer(Encoding.UTF8.GetBytes(clair))}}"}""");

    private Task<MessageRecu?> Recevoir() =>
        _verifiee.Recevoir(CancellationToken.None).WaitAsync(TimeSpan.FromSeconds(10));

    public static TheoryData<MessageRecu, string> Messages => new()
    {
        { new Offre("v=0\r\nété"), """{"k":"offre","sdp":"v=0\r\nété","n":1}""" },
        { new Offre("v=0\r\n", 2), """{"k":"offre","sdp":"v=0\r\n","n":2}""" },
        { new Reprendre(2), """{"k":"reprendre","n":2}""" },
        { new Reponse("v=0\r\n"), """{"k":"reponse","sdp":"v=0\r\n","n":1}""" },
        { new Candidat("candidate:1 1 udp", "0", 0), """{"k":"candidat","c":"candidate:1 1 udp","mid":"0","i":0,"n":1}""" },
        { new Candidat("candidate:2", null, 1), """{"k":"candidat","c":"candidate:2","i":1,"n":1}""" },
        { new Fin(), """{"k":"fin"}""" },
    };

    [Theory]
    [MemberData(nameof(Messages))]
    public async Task Aller_retour_de_chaque_message(MessageRecu message, string json)
    {
        DonnerChiffre(json);
        Assert.Equal(message, await Recevoir());

        await _verifiee.Envoyer(message, CancellationToken.None);
        var envoye = _telephone.Dechiffrer((string)(await _liaison.PairDuPc())["d"]!);
        DonnerChiffre(Encoding.UTF8.GetString(envoye));
        Assert.Equal(message, await Recevoir());
    }

    [Fact]
    public async Task Relais_demande_en_clair_au_serveur()
    {
        await _verifiee.Envoyer(new DemanderRelais(), CancellationToken.None);
        Assert.Equal("""{"t":"relais"}""", (await _liaison.MessageDuPc()).ToJsonString());
    }

    [Fact]
    public async Task Relais_du_serveur()
    {
        _liaison.Donner("""
            {"t":"relais","iceServers":[
              {"urls":["stun:a:3478","http://b","turn:c:3478?transport=udp"],"username":"u","credential":"p"},
              {"urls":"turns:d:443"},{"urls":["file:e"]},{"urls":5},7]}
            """);
        var serveurs = Assert.IsType<Relais>(await Recevoir()).Serveurs;
        Assert.Equal(2, serveurs.Count);
        Assert.Equal(["stun:a:3478", "turn:c:3478?transport=udp"], serveurs[0].Urls);
        Assert.Equal(("u", "p"), (serveurs[0].Utilisateur, serveurs[0].MotDePasse));
        Assert.Equal(["turns:d:443"], serveurs[1].Urls);
        Assert.Null(serveurs[1].Utilisateur);
    }

    [Fact]
    public async Task Secours_annonce_par_le_serveur()
    {
        var jeton = new string('a', 64);
        _liaison.Donner("""{"t":"relais","iceServers":[],"secours":"JETON"}""".Replace("JETON", jeton));
        Assert.Equal(new Secours(new Uri("wss://depano.test/secours/pc/123456"), jeton), Assert.IsType<Relais>(await Recevoir()).Secours);
    }

    /// <summary>Un serveur plus ancien ne propose pas de secours.</summary>
    [Theory]
    [InlineData("")]
    [InlineData(""","secours":5""")]
    [InlineData(""","secours":"a\r\nEntete: x" """)]
    [InlineData(""","secours":"abc" """)]
    public async Task Secours_absent_ou_illisible(string champ)
    {
        _liaison.Donner("""{"t":"relais","iceServers":[]""" + champ + "}");
        Assert.Null(Assert.IsType<Relais>(await Recevoir()).Secours);
    }

    [Theory]
    [InlineData("""{"k":"offre","sdp":"x"}""")]
    [InlineData("""{"t":"offre","sdp":"x"}""")]
    [InlineData("""{"t":"relais"}""")]
    [InlineData("""{"t":"relais","t":"relais"}""")]
    public async Task Offre_en_clair_refusee(string message)
    {
        _liaison.Donner(message);
        DonnerChiffre("""{"k":"fin"}""");
        Assert.Equal(new Fin(), await Recevoir());
    }

    [Theory]
    [InlineData("""{"k":"inconnu"}""")]
    [InlineData("""{"k":"offre"}""")]
    [InlineData("""{"k":"offre","sdp":5}""")]
    [InlineData("""{"k":"offre","sdp":"x","n":"1"}""")]
    [InlineData("""{"k":"offre","sdp":"\ud800"}""")]
    [InlineData("""{"k":"candidat","c":"x","i":"0"}""")]
    [InlineData("""{"k":"candidat","c":"x","i":1e20}""")]
    [InlineData("""{"k":"fin","k":"fin"}""")]
    [InlineData("[]")]
    [InlineData("pas du JSON")]
    public async Task Message_chiffre_inconnu(string clair)
    {
        DonnerChiffre(clair);
        DonnerChiffre("""{"k":"fin"}""");
        Assert.Equal(new Fin(), await Recevoir());
        Assert.False(_liaison.Fermee);
    }

    [Fact]
    public async Task Message_non_dechiffrable()
    {
        _liaison.DonnerPair("""{"e":"c","d":"AAAA"}""");
        Assert.Null(await Recevoir());
        Assert.True(_liaison.Fermee);
        await Assert.ThrowsAsync<IOException>(() => _verifiee.Envoyer(new Fin(), CancellationToken.None));
    }

    [Fact]
    public async Task Message_de_plus_de_11_kio()
    {
        await Assert.ThrowsAsync<ArgumentException>(
            () => _verifiee.Envoyer(new Offre(new string('a', 11 * 1024)), CancellationToken.None));
        Assert.True(_liaison.RienDuPc);

        // Un message de taille permise tient dans les 16 Kio du serveur.
        await _verifiee.Envoyer(new Offre(new string('a', 11 * 1024 - 30)), CancellationToken.None);
        var pair = await _liaison.PairDuPc();
        Assert.True(pair.ToJsonString().Length < 16 * 1024 - 100);
        Assert.NotEmpty(_telephone.Dechiffrer((string)pair["d"]!));
    }

    [Fact]
    public async Task Fermeture_apres_12_heures()
    {
        await using var verifiee = new LiaisonReprenable(new LiaisonExpiree(), Cle, cotePc: true);
        Assert.Null(await verifiee.Recevoir(CancellationToken.None));
    }

    private sealed class LiaisonExpiree : ILiaison
    {
        public Task Envoyer(string message, CancellationToken arret) => Task.CompletedTask;
        public Task<string?> Recevoir(CancellationToken arret) => throw new FinDuCodeException(MotifFin.Expire);
        public ValueTask DisposeAsync() => ValueTask.CompletedTask;
    }
}
