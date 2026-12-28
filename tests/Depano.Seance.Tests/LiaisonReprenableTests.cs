using System.Text;
using Microsoft.Extensions.Time.Testing;

namespace Depano.Seance.Tests;

public class LiaisonReprenableTests
{
    private const string Billet = "b1";
    private static readonly byte[] Cle = [.. Enumerable.Range(0, 32).Select(i => (byte)i)];
    private static readonly byte[] AleaTelephone = [.. Enumerable.Repeat((byte)7, 32)];
    private static readonly TimeSpan Delai = TimeSpan.FromSeconds(10);

    private readonly FakeTimeProvider _horloge = new();
    private readonly LiaisonFictive _premiere = new();
    private readonly LiaisonFictive _seconde = new();
    private readonly LiaisonReprenable _liaison;
    private CanalChiffre _telephone = new(Cle, cotePc: false);
    private Func<LiaisonFictive> _rejoindre;
    private int _essais;

    public LiaisonReprenableTests()
    {
        _rejoindre = () => _seconde;
        _liaison = new LiaisonReprenable(_premiere, Cle, cotePc: true, (billet, _) =>
        {
            Assert.Equal(Billet, billet);
            Interlocked.Increment(ref _essais);
            return Task.FromResult<ILiaison>(_rejoindre());
        }, _horloge);
        _premiere.Donner($$"""{"t":"billet","b":"{{Billet}}"}""");
    }

    private Task<MessageRecu?> Recevoir() => _liaison.Recevoir(CancellationToken.None);

    private void DonnerChiffre(LiaisonFictive liaison, string clair) =>
        liaison.DonnerPair($$"""{"e":"c","d":"{{_telephone.Chiffrer(Encoding.UTF8.GetBytes(clair))}}"}""");

    private static void DonnerAlea(LiaisonFictive liaison, int n = 1) =>
        liaison.DonnerPair($$"""{"e":"r","n":{{n}},"a":"{{Convert.ToBase64String(AleaTelephone)}}"}""");

    /// <summary>Joue le retour jusqu'au renouvellement des clés.</summary>
    private async Task Revenir(LiaisonFictive liaison, int n = 1)
    {
        liaison.Donner($$"""{"t":"retour","n":{{n}}}""");
        DonnerAlea(liaison, n);
        Assert.Equal(new Retablie(), await Recevoir().WaitAsync(Delai));
        var alea = await liaison.PairDuPc();
        Assert.Equal(("r", n), ((string?)alea["e"], (int)alea["n"]!));
        _telephone = CanalChiffre.Renouveler(Cle, Convert.FromBase64String((string)alea["a"]!), AleaTelephone, cotePc: false);
    }

    /// <summary>Avance l'horloge jusqu'à la fin de la tâche ou la durée donnée.</summary>
    private async Task Avancer(Task tache, TimeSpan duree)
    {
        for (var t = TimeSpan.Zero; t < duree && !tache.IsCompleted; t += TimeSpan.FromSeconds(1))
        {
            await Task.Delay(5);
            _horloge.Advance(TimeSpan.FromSeconds(1));
        }
        await Task.Delay(20);
    }

    [Fact]
    public async Task Reprise_transparente()
    {
        _premiere.Couper();
        await Revenir(_seconde);

        DonnerChiffre(_seconde, """{"k":"reprendre","n":1}""");
        Assert.Equal(new Reprendre(1), await Recevoir().WaitAsync(Delai));
        await _liaison.Envoyer(new Offre("x", 2), default);
        Assert.Equal("""{"k":"offre","sdp":"x","n":2}""",
            Encoding.UTF8.GetString(_telephone.Dechiffrer((string)(await _seconde.PairDuPc())["d"]!)));
    }

    [Fact]
    public async Task Retour_du_telephone_seul()
    {
        _premiere.Donner("""{"t":"depart"}""");
        await Revenir(_premiere);
        Assert.Equal(0, _essais);
    }

    [Fact]
    public async Task Deux_retours_rapproches()
    {
        _premiere.Donner("""{"t":"retour","n":1}""");
        _premiere.Donner("""{"t":"retour","n":2}""");
        DonnerAlea(_premiere, n: 1);
        DonnerAlea(_premiere, n: 2);
        Assert.Equal(new Retablie(), await Recevoir().WaitAsync(Delai));
        Assert.Equal(1, (int)(await _premiere.PairDuPc())["n"]!);
        var alea = await _premiere.PairDuPc();
        _telephone = CanalChiffre.Renouveler(Cle, Convert.FromBase64String((string)alea["a"]!), AleaTelephone, cotePc: false);
        DonnerChiffre(_premiere, """{"k":"fin"}""");
        Assert.Equal(new Fin(), await Recevoir().WaitAsync(Delai));
    }

    [Fact]
    public async Task Alea_repete_ignore()
    {
        await Revenir(_premiere);
        DonnerAlea(_premiere);
        DonnerChiffre(_premiere, """{"k":"fin"}""");
        Assert.Equal(new Fin(), await Recevoir().WaitAsync(Delai));
    }

    [Fact]
    public async Task Ancien_message_rejoue()
    {
        var ancien = _telephone.Chiffrer("""{"k":"fin"}"""u8.ToArray());
        await Revenir(_premiere);
        _premiere.DonnerPair($$"""{"e":"c","d":"{{ancien}}"}""");
        Assert.Null(await Recevoir().WaitAsync(Delai));
        Assert.True(_premiere.Fermee);
        Assert.Equal(0, _essais);
    }

    [Fact]
    public async Task Message_entre_retour_et_alea()
    {
        _premiere.Donner("""{"t":"retour","n":1}""");
        DonnerChiffre(_premiere, """{"k":"fin"}""");
        DonnerAlea(_premiere);
        Assert.Equal(new Retablie(), await Recevoir().WaitAsync(Delai));
        Assert.False(_premiere.Fermee);
    }

    [Theory]
    [InlineData("""{"e":"r","n":1,"a":"AAAA"}""")]
    [InlineData("""{"e":"r","n":1}""")]
    [InlineData("""{"e":"r","n":1,"a":"é"}""")]
    public async Task Alea_invalide_ignore(string message)
    {
        _premiere.Donner("""{"t":"retour","n":1}""");
        _premiere.DonnerPair(message);
        DonnerAlea(_premiere);
        Assert.Equal(new Retablie(), await Recevoir().WaitAsync(Delai));
    }

    [Fact]
    public async Task Essais_de_retour()
    {
        _rejoindre = () => throw new FinDuCodeException(MotifFin.ServeurInjoignable);
        _premiere.Couper();
        var reception = Recevoir();
        await Avancer(reception, TimeSpan.FromSeconds(50));
        Assert.False(reception.IsCompleted);
        Assert.InRange(_essais, 24, 27);
        await Avancer(reception, TimeSpan.FromSeconds(15));
        Assert.Null(await reception.WaitAsync(Delai));
        Assert.InRange(_essais, 29, 32);
    }

    [Fact]
    public async Task Retours_aussitot_coupes()
    {
        _rejoindre = () =>
        {
            Assert.InRange(_essais, 0, 100);
            var liaison = new LiaisonFictive();
            liaison.Couper();
            return liaison;
        };
        _premiere.Couper();
        var reception = Task.Run(Recevoir);
        await Avancer(reception, TimeSpan.FromSeconds(20));
        Assert.InRange(_essais, 9, 12);
        await _liaison.DisposeAsync();
        Assert.Null(await reception.WaitAsync(Delai));
    }

    [Fact]
    public async Task Retour_refuse()
    {
        _rejoindre = () => throw new FinDuCodeException(MotifFin.Expire);
        _premiere.Couper();
        Assert.Null(await Recevoir().WaitAsync(Delai));
        Assert.Equal(1, _essais);
    }

    [Fact]
    public async Task Fermeture_pendant_une_coupure()
    {
        _rejoindre = () => throw new FinDuCodeException(MotifFin.ServeurInjoignable);
        _premiere.Couper();
        var reception = Recevoir();
        await Avancer(reception, TimeSpan.FromSeconds(5));
        await _liaison.DisposeAsync();
        Assert.Null(await reception.WaitAsync(Delai));
        var essais = _essais;
        await Avancer(Task.Delay(Timeout.Infinite), TimeSpan.FromSeconds(10));
        Assert.Equal(essais, _essais);
    }

    [Fact]
    public async Task Fin_signalee_au_serveur()
    {
        var reception = Recevoir();
        await _liaison.DisposeAsync();
        Assert.Equal("fin", (string?)(await _premiere.MessageDuPc())["t"]);
        Assert.Null(await reception.WaitAsync(Delai));
        Assert.Equal(0, _essais);
    }

    [Theory]
    [InlineData("""{"t":"depart"}""")]
    [InlineData("""{"t":"retour","n":1}""")]
    public async Task Envoi_pendant_une_coupure(string evenement)
    {
        _premiere.Donner(evenement);
        _ = Recevoir();
        while (!_premiere.Reception) await Task.Delay(5);
        await Task.Delay(50);
        await Assert.ThrowsAsync<IOException>(() => _liaison.Envoyer(new Fin(), default));
    }
}
