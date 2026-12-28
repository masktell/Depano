using System.Text;
using System.Text.Json;

namespace Depano.Seance.Tests;

public class CanalChiffreTests
{
    private static readonly JsonElement Canal = Vecteurs.Json.GetProperty("canal");
    private static readonly byte[] Cle = Canal.GetProperty("cleCommune").GetBytesFromBase64();
    private readonly CanalChiffre _pc = new(Cle, cotePc: true);
    private readonly CanalChiffre _aidant = new(Cle, cotePc: false);

    private static string[] Liste(string nom) => [.. Canal.GetProperty(nom).EnumerateArray().Select(e => e.GetString()!)];

    [Fact]
    public void Aller_retour()
    {
        foreach (var clair in new[] { "Été"u8.ToArray(), [], new byte[10_000] })
        {
            Assert.Equal(clair, _aidant.Dechiffrer(_pc.Chiffrer(clair)));
            Assert.Equal(clair, _pc.Dechiffrer(_aidant.Chiffrer(clair)));
        }
    }

    [Fact]
    public void Message_rejoue()
    {
        var message = _pc.Chiffrer([1]);
        _aidant.Dechiffrer(message);
        Assert.Throws<VerificationException>(() => _aidant.Dechiffrer(message));
    }

    [Fact]
    public void Message_modifie_puis_canal_ferme()
    {
        var premier = _pc.Chiffrer([1, 2, 3]);
        var octets = Convert.FromBase64String(premier);
        octets[0] ^= 1;
        Assert.Throws<VerificationException>(() => _aidant.Dechiffrer(Convert.ToBase64String(octets)));
        Assert.Throws<VerificationException>(() => _aidant.Dechiffrer(premier));
        Assert.Throws<VerificationException>(() => _aidant.Chiffrer([1]));
    }

    [Fact]
    public void Message_saute()
    {
        _pc.Chiffrer([1]);
        Assert.Throws<VerificationException>(() => _aidant.Dechiffrer(_pc.Chiffrer([2])));
    }

    [Fact]
    public void Message_renvoye_par_le_meme_cote() =>
        Assert.Throws<VerificationException>(() => _pc.Dechiffrer(_pc.Chiffrer([1])));

    [Theory]
    [InlineData("")]
    [InlineData("AAAA")]
    [InlineData("pas du base64 !")]
    public void Message_illisible(string message) =>
        Assert.Throws<VerificationException>(() => _pc.Dechiffrer(message));

    [Fact]
    public void Cle_renouvelee()
    {
        var pc = CanalChiffre.Renouveler(Cle, Canal.GetProperty("aleaPc").GetBytesFromBase64(),
            Canal.GetProperty("aleaAidant").GetBytesFromBase64(), cotePc: true);
        Assert.Equal(Liste("renouvelePcVersAidant"),
            Liste("clairs").Select(Encoding.UTF8.GetBytes).Select(pc.Chiffrer));
    }

    [Fact]
    public void Vecteurs_du_canal()
    {
        var clairs = Liste("clairs").Select(Encoding.UTF8.GetBytes).ToArray();
        Assert.Equal(Liste("pcVersAidant"), clairs.Select(_pc.Chiffrer));
        Assert.Equal(Liste("aidantVersPc"), clairs.Select(_aidant.Chiffrer));
    }
}
