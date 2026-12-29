using System.Text;
using System.Text.Encodings.Web;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace Depano.Seance;

/// <summary>Message reçu une fois l'autre appareil vérifié.</summary>
public abstract record MessageRecu;

/// <summary><c>Numero</c> désigne la connexion : chaque reprise en crée une nouvelle.</summary>
public sealed record Offre(string Sdp, int Numero = 1) : MessageRecu;

public sealed record Reponse(string Sdp, int Numero = 1) : MessageRecu;

/// <summary>Adresse par laquelle l'autre appareil peut être joint.</summary>
public sealed record Candidat(string Texte, string? Mid, int Index, int Numero = 1) : MessageRecu;

public sealed record Fin : MessageRecu;

/// <summary>Le téléphone a perdu la connexion et en demande une nouvelle.</summary>
public sealed record Reprendre(int Numero) : MessageRecu;

/// <summary>Produit par la liaison elle-même : après une coupure, l'échange est de nouveau possible.</summary>
public sealed record Retablie : MessageRecu;

/// <summary>Demande au serveur des identifiants récents pour le relais.</summary>
public sealed record DemanderRelais : MessageRecu;

/// <summary>Donné en clair par le serveur, seul message à ne pas venir de l'autre appareil.</summary>
public sealed record Relais(IReadOnlyList<ServeurIce> Serveurs, Secours? Secours = null) : MessageRecu;

/// <summary>Liaison par le serveur, pour deux appareils qui ne se joignent pas directement. Adresse ws:// ou wss://.</summary>
public sealed record Secours(Uri Adresse, string Jeton);

public sealed record ServeurIce(string[] Urls, string? Utilisateur, string? MotDePasse);

internal static class Negociation
{
    /// <summary>Une fois chiffré, le message tient dans les 16 Kio acceptés par le serveur.</summary>
    private const int TailleMaximum = 11 * 1024;
    private static readonly string[] Protocoles = ["stun:", "turn:", "turns:"];
    private static readonly JsonSerializerOptions Lisible = new() { Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping };

    public static byte[] Ecrire(MessageRecu message)
    {
        var json = message switch
        {
            Offre o => new JsonObject { ["k"] = "offre", ["sdp"] = o.Sdp, ["n"] = o.Numero },
            Reponse r => new JsonObject { ["k"] = "reponse", ["sdp"] = r.Sdp, ["n"] = r.Numero },
            Candidat c => new JsonObject
            {
                ["k"] = "candidat", ["c"] = c.Texte, ["mid"] = c.Mid, ["i"] = c.Index, ["n"] = c.Numero,
            },
            Reprendre r => new JsonObject { ["k"] = "reprendre", ["n"] = r.Numero },
            Fin => new JsonObject { ["k"] = "fin" },
            _ => throw new ArgumentException("Message sans envoi possible", nameof(message)),
        };
        var clair = Encoding.UTF8.GetBytes(json.ToJsonString(Lisible));
        return clair.Length <= TailleMaximum ? clair : throw new ArgumentException("Message trop long", nameof(message));
    }

    /// <summary>Renvoie null pour un message inconnu ou incomplet.</summary>
    public static MessageRecu? Lire(byte[] clair)
    {
        try
        {
            var json = JsonNode.Parse(clair) as JsonObject;
            return Messages.Texte(json, "k") switch
            {
                "offre" when Messages.Texte(json, "sdp") is { } sdp && Messages.Entier(json, "n") is { } n => new Offre(sdp, n),
                "reponse" when Messages.Texte(json, "sdp") is { } sdp && Messages.Entier(json, "n") is { } n => new Reponse(sdp, n),
                "candidat" when Messages.Texte(json, "c") is { } c && Messages.Entier(json, "i") is { } i
                    && Messages.Entier(json, "n") is { } n => new Candidat(c, Messages.Texte(json, "mid"), i, n),
                "fin" => new Fin(),
                "reprendre" when Messages.Entier(json, "n") is { } n => new Reprendre(n),
                _ => null,
            };
        }
        catch (Exception e) when (e is JsonException || Messages.EstIllisible(e))
        {
            return null;
        }
    }

    public static Relais? LireRelais(JsonObject? json)
    {
        try
        {
            if (json?["iceServers"] is not JsonArray liste) return null;
            var serveurs = new List<ServeurIce>();
            foreach (var s in liste.OfType<JsonObject>())
            {
                var urls = (s["urls"] is JsonArray plusieurs ? [.. plusieurs] : new[] { s["urls"] })
                    .Select(u => u is JsonValue v && v.TryGetValue(out string? texte) ? texte : "")
                    .Where(u => Protocoles.Any(p => u.StartsWith(p, StringComparison.Ordinal)))
                    .ToArray();
                if (urls.Length > 0)
                    serveurs.Add(new ServeurIce(urls, Messages.Texte(s, "username"), Messages.Texte(s, "credential")));
            }
            return new Relais(serveurs);
        }
        catch (Exception e) when (Messages.EstIllisible(e))
        {
            return null;
        }
    }
}
