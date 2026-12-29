using System.Text.Encodings.Web;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace Depano.Seance;

/// <summary>Messages de la liaison entre le service et l'agent, une ligne JSON chacun, sans chiffrement.</summary>
public static class MessagesTube
{
    private static readonly JsonSerializerOptions Lisible = new() { Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping };

    public static string Ecrire(MessageRecu message) => message switch
    {
        Retablie => """{"k":"retablie"}""",
        DemanderRelais => """{"k":"demander_relais"}""",
        Relais r => new JsonObject
        {
            ["k"] = "relais",
            ["iceServers"] = new JsonArray([.. r.Serveurs.Select(s => new JsonObject
            {
                ["urls"] = new JsonArray([.. s.Urls.Select(u => JsonValue.Create(u))]),
                ["username"] = s.Utilisateur, ["credential"] = s.MotDePasse,
            })]),
            ["secours"] = r.Secours is null ? null : new JsonObject { ["adresse"] = r.Secours.Adresse.AbsoluteUri, ["jeton"] = r.Secours.Jeton },
        }.ToJsonString(Lisible),
        _ => Encoding.UTF8.GetString(Negociation.Ecrire(message)),
    };

    private static Secours? LireSecours(JsonObject? json) =>
        Uri.TryCreate(Messages.Texte(json, "adresse"), UriKind.Absolute, out var adresse) && Messages.Texte(json, "jeton") is { } jeton
            ? new Secours(adresse, jeton) : null;

    /// <summary>Renvoie null pour un message inconnu ou incomplet.</summary>
    public static MessageRecu? Lire(string ligne)
    {
        try
        {
            var json = JsonNode.Parse(ligne) as JsonObject;
            return Messages.Texte(json, "k") switch
            {
                "retablie" => new Retablie(),
                "demander_relais" => new DemanderRelais(),
                "relais" when Negociation.LireRelais(json) is { } relais => relais with { Secours = LireSecours(json?["secours"] as JsonObject) },
                _ => Negociation.Lire(Encoding.UTF8.GetBytes(ligne)),
            };
        }
        catch (JsonException)
        {
            return null;
        }
    }
}
