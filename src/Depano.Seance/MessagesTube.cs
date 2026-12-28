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
        }.ToJsonString(Lisible),
        _ => Encoding.UTF8.GetString(Negociation.Ecrire(message)),
    };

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
                "relais" => Negociation.LireRelais(json),
                _ => Negociation.Lire(Encoding.UTF8.GetBytes(ligne)),
            };
        }
        catch (JsonException)
        {
            return null;
        }
    }
}
