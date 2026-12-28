using System.Text.Json.Nodes;
using Org.BouncyCastle.Crypto.Agreement.JPake;
using Org.BouncyCastle.Crypto.Digests;
using Org.BouncyCastle.Math;
using Org.BouncyCastle.Security;
using Org.BouncyCastle.Utilities;

namespace Depano.Seance;

/// <summary>Message refusé : invalide, hors d'ordre ou produit avec un autre secret.</summary>
public sealed class VerificationException(string message, Exception? cause = null) : Exception(message, cause);

/// <summary>
/// Prouve à chaque appareil que l'autre connaît le même secret (J-PAKE avec confirmation de clé).
/// Un seul usage : après un refus, tout est refusé.
/// </summary>
public sealed class Verification
{
    public const string Pc = "depano-pc";
    public const string Aidant = "depano-aidant";

    private static readonly JPakePrimeOrderGroup Groupe = JPakePrimeOrderGroups.NIST_3072;
    private static readonly int TailleCle = (Groupe.P.BitLength + 7) / 8;

    private readonly string _autre;
    private readonly JPakeParticipant _participant;
    // Chaque message est préparé avant de lire celui de l'autre : Bouncy Castle impose cet ordre.
    private readonly string _tour1;
    private string? _tour2;
    private string? _tour3;
    private BigInteger? _cle;
    private bool _confirmee;
    private bool _refusee;

    public Verification(string moi, string autre, string secret)
    {
        _autre = autre;
        _participant = new JPakeParticipant(moi, secret.ToCharArray(), Groupe, new Sha256Digest(), new SecureRandom());
        var tour = _participant.CreateRound1PayloadToSend();
        _tour1 = new JsonObject
        {
            ["e"] = "tour1",
            ["gx1"] = Ecrire(tour.Gx1),
            ["gx2"] = Ecrire(tour.Gx2),
            ["k1"] = Ecrire(tour.KnowledgeProofForX1),
            ["k2"] = Ecrire(tour.KnowledgeProofForX2),
        }.ToJsonString();
    }

    public string Tour1() => Etape(() => _tour1);
    public string Tour2() => Etape(() => _tour2 ?? throw new InvalidOperationException("Tour 1 non reçu"));
    public string Tour3() => Etape(() => _tour3 ?? throw new InvalidOperationException("Tour 2 non reçu"));

    public void RecevoirTour1(string message) => Recevoir(message, m =>
    {
        _participant.ValidateRound1PayloadReceived(new JPakeRound1Payload(_autre,
            Entier(m["gx1"]), Entier(m["gx2"]), Preuve(m["k1"]), Preuve(m["k2"])));
        var tour = _participant.CreateRound2PayloadToSend();
        _tour2 = new JsonObject
        {
            ["e"] = "tour2",
            ["a"] = Ecrire(tour.A),
            ["k"] = Ecrire(tour.KnowledgeProofForX2s),
        }.ToJsonString();
    });

    public void RecevoirTour2(string message) => Recevoir(message, m =>
    {
        _participant.ValidateRound2PayloadReceived(new JPakeRound2Payload(_autre, Entier(m["a"]), Preuve(m["k"])));
        _cle = _participant.CalculateKeyingMaterial();
        _tour3 = new JsonObject
        {
            ["e"] = "tour3",
            ["t"] = Ecrire(_participant.CreateRound3PayloadToSend(_cle).MacTag),
        }.ToJsonString();
    });

    public void RecevoirTour3(string message) => Recevoir(message, m =>
    {
        _participant.ValidateRound3PayloadReceived(new JPakeRound3Payload(_autre, Entier(m["t"])), _cle!);
        _confirmee = true;
    });

    /// <summary>Disponible seulement après la confirmation de l'autre appareil.</summary>
    public byte[] CleCommune() => Etape(() => _confirmee
        ? BigIntegers.AsUnsignedByteArray(TailleCle, _cle!)
        : throw new InvalidOperationException("Clé non confirmée"));

    private void Recevoir(string message, Action<JsonObject> lire) => Etape(() =>
    {
        lire(JsonNode.Parse(message)!.AsObject());
        return true;
    });

    /// <summary>Toute erreur, quelle qu'elle soit, met fin à la vérification.</summary>
    private T Etape<T>(Func<T> action)
    {
        if (_refusee) throw new VerificationException("Vérification déjà refusée");
        try
        {
            return action();
        }
        catch (Exception e)
        {
            _refusee = true;
            throw new VerificationException("Message refusé", e);
        }
    }

    private static string Ecrire(BigInteger n) => n.ToString(16);
    private static JsonArray Ecrire(BigInteger[] preuve) => [.. preuve.Select(n => (JsonNode)Ecrire(n))];
    private static BigInteger Entier(JsonNode? n) => new(n!.GetValue<string>(), 16);

    private static BigInteger[] Preuve(JsonNode? n) => n!.AsArray() is { Count: 2 } liste
        ? [Entier(liste[0]), Entier(liste[1])]
        : throw new FormatException("Preuve incomplète");
}
