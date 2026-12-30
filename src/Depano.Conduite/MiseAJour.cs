using System.Text.Json;
using System.Text.RegularExpressions;

namespace Depano.Conduite;

/// <summary>Version plus récente de Dépano C, à télécharger par le navigateur.</summary>
public sealed partial record MiseAJour(Version Numero, Uri Adresse)
{
    private const string Publications = "https://api.github.com/repos/masktell/Depano/releases/latest";
    private const string Fichiers = "https://github.com/masktell/Depano/releases/download/";

    /// <summary>Sous Linux, un programme installé se met à jour par le paquet, un fichier isolé par un autre fichier.</summary>
    private static string Programme => !OperatingSystem.IsLinux() ? "Depano-C.exe"
        : Environment.ProcessPath?.StartsWith("/usr/", StringComparison.Ordinal) == true ? "Depano-C-Linux.deb" : "Depano-C-Linux";

    /// <summary>Cherche la dernière version publiée. Null s'il n'y a rien de nouveau ou pas de réponse.</summary>
    public static async Task<MiseAJour?> Chercher(Version actuelle, HttpMessageHandler? reseau = null)
    {
        using var client = new HttpClient(reseau ?? new HttpClientHandler()) { Timeout = TimeSpan.FromSeconds(15), MaxResponseContentBufferSize = 1 << 20 };
        client.DefaultRequestHeaders.UserAgent.ParseAdd("Depano");
        try
        {
            return Lire(await client.GetStringAsync(Publications), actuelle);
        }
        catch (Exception e) when (e is HttpRequestException or TaskCanceledException)
        {
            return null;
        }
    }

    /// <summary>Lit la description d'une version publiée. Seul le programme rangé avec le projet est accepté.</summary>
    internal static MiseAJour? Lire(string reponse, Version actuelle)
    {
        try
        {
            using var document = JsonDocument.Parse(reponse);
            var publication = document.RootElement;
            var nom = publication.GetProperty("tag_name").GetString() ?? "";
            if (!Forme().IsMatch(nom) || !Version.TryParse(nom[1..], out var numero) || numero <= actuelle) return null;
            var adresse = Fichiers + nom + "/" + Programme;
            return publication.GetProperty("assets").EnumerateArray().Any(f => f.GetProperty("browser_download_url").GetString() == adresse)
                ? new MiseAJour(numero, new Uri(adresse)) : null;
        }
        catch (Exception e) when (e is JsonException or InvalidOperationException or KeyNotFoundException)
        {
            return null;
        }
    }

    // Même règle dans Dépano S (MiseAJour.kt).
    [GeneratedRegex(@"\Av[0-9]{1,5}\.[0-9]{1,5}\.[0-9]{1,5}\z")]
    private static partial Regex Forme();
}
