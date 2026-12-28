using System.Text.Json;

namespace Depano.Windows.Entrees;

public enum BoutonSouris { Gauche, Droit }

/// <summary>Action envoyée par l'aidant.</summary>
public abstract record ActionDistante
{
    private const int TexteMaximum = 1000;
    // Au-delà, la valeur ne peut pas être une durée en millisecondes.
    private const long InstantMaximum = 1L << 50;

    /// <summary>Moment de l'action en millisecondes, selon l'horloge de l'aidant.</summary>
    public long? Instant { get; init; }

    /// <summary>Lit un message JSON. Renvoie false si le message n'est pas valide.</summary>
    public static bool Lire(string json, out ActionDistante? action)
    {
        action = null;
        try
        {
            using var document = JsonDocument.Parse(json);
            action = Interpreter(document.RootElement);
            if (action is not null && document.RootElement.TryGetProperty("i", out var i))
                action = i.GetInt64() is var instant and >= 0 and <= InstantMaximum ? action with { Instant = instant } : null;
        }
        // JsonElement signale ainsi un type inattendu, un champ absent ou un nombre hors limites.
        catch (Exception e) when (e is JsonException or InvalidOperationException
            or KeyNotFoundException or FormatException)
        {
            action = null;
        }
        return action is not null;
    }

    private static ActionDistante? Interpreter(JsonElement m)
    {
        switch (m.GetProperty("t").GetString())
        {
            case "deplacer":
                return new Deplacer(m.GetProperty("x").GetInt32(), m.GetProperty("y").GetInt32());
            case "bouton":
                BoutonSouris? bouton = m.GetProperty("b").GetString() switch
                {
                    "gauche" => BoutonSouris.Gauche,
                    "droit" => BoutonSouris.Droit,
                    _ => null,
                };
                return bouton is { } b ? new Bouton(b, m.GetProperty("bas").GetBoolean()) : null;
            case "molette":
                return new Molette(m.GetProperty("d").GetInt32());
            case "touche":
                var code = m.GetProperty("c").GetInt32();
                return code is >= 1 and <= 254
                    ? new Touche((ushort)code, m.GetProperty("bas").GetBoolean())
                    : null;
            case "texte":
                var texte = m.GetProperty("v").GetString();
                return texte is { Length: > 0 and <= TexteMaximum } ? new Texte(texte) : null;
            case "elever":
                return new Elever();
            case "choisir":
                return new Choisir(m.GetProperty("n").GetInt32());
            case "redemarrer":
                return new Redemarrer();
            default:
                return null;
        }
    }
}

public sealed record Deplacer(int X, int Y) : ActionDistante;
public sealed record Bouton(BoutonSouris Quel, bool Enfonce) : ActionDistante;
public sealed record Molette(int Delta) : ActionDistante;
public sealed record Touche(ushort Code, bool Enfoncee) : ActionDistante;
public sealed record Texte(string Valeur) : ActionDistante;

/// <summary>Demande au parent les droits administrateur.</summary>
public sealed record Elever : ActionDistante;

/// <summary>Affiche un autre écran du PC.</summary>
public sealed record Choisir(int Numero) : ActionDistante;
public sealed record Redemarrer : ActionDistante;
