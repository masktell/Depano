using System.Text.Json;

namespace Depano.Seance.Tests;

/// <summary>Valeurs communes aux tests C# et Kotlin, produites par OpenSSL.</summary>
internal static class Vecteurs
{
    public static readonly JsonElement Json =
        JsonDocument.Parse(File.ReadAllText(Path.Combine(AppContext.BaseDirectory, "seance.json"))).RootElement;

    public static string Texte(string nom) => Json.GetProperty(nom).GetString()!;
    public static byte[] Octets(string nom) => Json.GetProperty(nom).GetBytesFromBase64();
}
