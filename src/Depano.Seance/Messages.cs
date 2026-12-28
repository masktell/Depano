using System.Text.Json;
using System.Text.Json.Nodes;

namespace Depano.Seance;

/// <summary>Lecture et écriture des messages du serveur, traités comme non fiables.</summary>
internal static class Messages
{
    public static string Pair(JsonObject m) => new JsonObject { ["t"] = "pair", ["m"] = m }.ToJsonString();
    public static string Pair(string m) => Pair(JsonNode.Parse(m)!.AsObject());

    /// <summary>Un message illisible donne un type null.</summary>
    public static (string? Type, JsonObject? Contenu) Lire(string message)
    {
        try
        {
            var json = JsonNode.Parse(message) as JsonObject;
            var type = Texte(json, "t");
            return (type, type == "pair" ? json!["m"] as JsonObject : json);
        }
        catch (Exception e) when (e is JsonException || EstIllisible(e))
        {
            return (null, null);
        }
    }

    /// <summary>Champ répété ou texte Unicode invalide : ces erreurs n'apparaissent qu'à l'usage du message.</summary>
    public static bool EstIllisible(Exception e) => e is ArgumentException or InvalidOperationException;

    /// <summary>Renvoie null si le champ est absent, d'un autre type ou illisible.</summary>
    public static string? Texte(JsonObject? json, string champ)
    {
        try
        {
            return json?[champ] is JsonValue v && v.TryGetValue(out string? texte) ? texte : null;
        }
        catch (Exception e) when (EstIllisible(e))
        {
            return null;
        }
    }

    /// <summary>Renvoie null si le champ est absent, d'un autre type ou illisible.</summary>
    public static int? Entier(JsonObject? json, string champ)
    {
        try
        {
            return json?[champ] is JsonValue v && v.TryGetValue(out int nombre) ? nombre : null;
        }
        catch (Exception e) when (EstIllisible(e))
        {
            return null;
        }
    }
}
