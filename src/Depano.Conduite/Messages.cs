using System.Text.Json;
using System.Text.Json.Nodes;

namespace Depano.Conduite;

/// <summary>Ce que le parent demande depuis la fenêtre.</summary>
public abstract record DemandeInterface;

public sealed record DemanderCode : DemandeInterface;

/// <summary><c>Numero</c> désigne la demande affichée : une réponse tardive ne vaut pas pour la suivante.</summary>
public sealed record Accepter(int Numero) : DemandeInterface;
public sealed record Refuser(int Numero) : DemandeInterface;
public sealed record Arreter : DemandeInterface;

public enum Etape { Accueil, Preparation, Code, Demande, EnCours, Reconnexion, Fin }

public enum MotifArret
{
    PasDeConnexion, CodeExpire, TropDErreurs, AidantParti, ServeurRefuse, ArreteeSurLePc,
    ArreteeParLAidant, ConnexionPerdue, ConnexionImpossible, SessionChangee, Erreur,
}

/// <summary>Ce que la fenêtre doit afficher. <c>Reste</c> est en secondes.</summary>
public sealed record EtatInterface(Etape Etape, string? Code = null, int? Reste = null, int? Demande = null,
    MotifArret? Motif = null);

/// <summary>Lecture prudente : un message mal formé n'a pas de valeur.</summary>
internal static class Json
{
    public static T? Lire<T>(string ligne, Func<JsonObject, T?> interpreter) where T : class
    {
        try
        {
            return JsonNode.Parse(ligne) is JsonObject m ? interpreter(m) : null;
        }
        // Un champ répété ou un texte Unicode invalide n'apparaît qu'à la lecture du champ.
        catch (Exception e) when (e is JsonException or ArgumentException or InvalidOperationException or FormatException)
        {
            return null;
        }
    }

    public static string? Texte(JsonObject m, string champ) =>
        m[champ] is JsonValue v && v.TryGetValue(out string? texte) ? texte : null;

    public static int? Entier(JsonObject m, string champ) =>
        m[champ] is JsonValue v && v.TryGetValue(out int nombre) ? nombre : null;
}
