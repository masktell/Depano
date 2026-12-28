namespace Depano.Seance.Tests;

public class VerificationTests
{
    internal const string Secret = "854b0d35f5461c6857a708c40f054338ffa7c5d84bbec6e19ca253d18bf994fa";

    internal static (Verification Pc, Verification Aidant) Paire(string secretAidant = Secret) =>
        (new(Verification.Pc, Verification.Aidant, Secret), new(Verification.Aidant, Verification.Pc, secretAidant));

    private static void DeuxPremiersTours(Verification pc, Verification aidant)
    {
        pc.RecevoirTour1(aidant.Tour1());
        aidant.RecevoirTour1(pc.Tour1());
        pc.RecevoirTour2(aidant.Tour2());
        aidant.RecevoirTour2(pc.Tour2());
    }

    [Fact]
    public void Meme_secret()
    {
        var (pc, aidant) = Paire();
        DeuxPremiersTours(pc, aidant);
        pc.RecevoirTour3(aidant.Tour3());
        aidant.RecevoirTour3(pc.Tour3());
        Assert.Equal(384, pc.CleCommune().Length);
        Assert.Equal(pc.CleCommune(), aidant.CleCommune());
    }

    [Fact]
    public void Secret_different()
    {
        var (pc, aidant) = Paire(Secret.Replace('8', '9'));
        DeuxPremiersTours(pc, aidant);
        Assert.Throws<VerificationException>(() => pc.RecevoirTour3(aidant.Tour3()));
        Assert.Throws<VerificationException>(pc.CleCommune);
        Assert.Throws<VerificationException>(pc.Tour3);
    }

    [Fact]
    public void Message_renvoye_a_son_auteur()
    {
        var (pc, aidant) = Paire();
        Assert.Throws<VerificationException>(() => pc.RecevoirTour1(pc.Tour1()));

        (pc, aidant) = Paire();
        pc.RecevoirTour1(aidant.Tour1());
        aidant.RecevoirTour1(pc.Tour1());
        Assert.Throws<VerificationException>(() => pc.RecevoirTour2(pc.Tour2()));

        (pc, aidant) = Paire();
        DeuxPremiersTours(pc, aidant);
        Assert.Throws<VerificationException>(() => pc.RecevoirTour3(pc.Tour3()));
    }

    [Theory]
    [InlineData("")]
    [InlineData("null")]
    [InlineData("[]")]
    public void Message_illisible(string message)
    {
        var (pc, _) = Paire();
        Assert.Throws<VerificationException>(() => pc.RecevoirTour1(message));
    }

    [Fact]
    public void Tour_dans_le_desordre()
    {
        var (pc, aidant) = Paire();
        pc.RecevoirTour1(aidant.Tour1());
        aidant.RecevoirTour1(pc.Tour1());
        var tour2 = aidant.Tour2();
        Assert.Throws<VerificationException>(() => Paire().Pc.RecevoirTour2(tour2));
        Assert.Throws<VerificationException>(() => Paire().Pc.Tour2());
        Assert.Throws<VerificationException>(() => pc.RecevoirTour1(aidant.Tour1()));
    }

    [Fact]
    public void Cle_avant_confirmation()
    {
        var (pc, aidant) = Paire();
        DeuxPremiersTours(pc, aidant);
        Assert.Throws<VerificationException>(pc.CleCommune);
    }
}
