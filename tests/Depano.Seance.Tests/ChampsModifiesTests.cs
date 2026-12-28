using System.Text.Json.Nodes;
using static Depano.Seance.Tests.VerificationTests;

namespace Depano.Seance.Tests;

/// <summary>Une classe par tour : xUnit les exécute en parallèle.</summary>
public abstract class ChampsModifies
{
    protected static void Verifier(int tour, string champ)
    {
        foreach (var valeur in new JsonNode?[] { null, "2", "0", "pas un nombre", 5, new JsonArray("2"), new JsonArray("2", "3") })
        {
            var (pc, aidant) = Paire();
            if (tour == 1) { Refuse(pc.RecevoirTour1, aidant.Tour1()); continue; }
            pc.RecevoirTour1(aidant.Tour1());
            aidant.RecevoirTour1(pc.Tour1());
            if (tour == 2) { Refuse(pc.RecevoirTour2, aidant.Tour2()); continue; }
            pc.RecevoirTour2(aidant.Tour2());
            aidant.RecevoirTour2(pc.Tour2());
            Refuse(pc.RecevoirTour3, aidant.Tour3());

            void Refuse(Action<string> recevoir, string message)
            {
                var json = JsonNode.Parse(message)!.AsObject();
                Assert.True(json.Remove(champ));
                if (valeur is not null) json[champ] = valeur;
                Assert.Throws<VerificationException>(() => recevoir(json.ToJsonString()));
            }
        }
    }
}

public class ChampsTour1Tests : ChampsModifies
{
    [Theory]
    [InlineData("gx1")]
    [InlineData("gx2")]
    [InlineData("k1")]
    [InlineData("k2")]
    public void Champ_modifie_ou_absent(string champ) => Verifier(1, champ);
}

public class ChampsTour2Tests : ChampsModifies
{
    [Theory]
    [InlineData("a")]
    [InlineData("k")]
    public void Champ_modifie_ou_absent(string champ) => Verifier(2, champ);
}

public class ChampsTour3Tests : ChampsModifies
{
    [Theory]
    [InlineData("t")]
    public void Champ_modifie_ou_absent(string champ) => Verifier(3, champ);
}
