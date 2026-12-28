using System.Text.RegularExpressions;
using Depano.Seance;

namespace Depano.Conduite;

/// <summary>Ce que l'aidant a réglé sur ce PC.</summary>
public sealed partial record Reglages(Uri Serveur, MotDePasseAidant MotDePasse)
{
    /// <summary>
    /// Lit l'adresse complète du serveur, chez n'importe quel hébergeur. « https:// » est ajouté s'il manque. Renvoie
    /// null si ce n'est pas une adresse chiffrée.
    /// </summary>
    public static Uri? LireAdresse(string saisie) =>
        Forme().Match(saisie.Trim()) is { Success: true } m
        && Uri.TryCreate("wss://" + m.Groups[1].Value.TrimEnd('/'), UriKind.Absolute, out var adresse) ? adresse : null;

    /// <summary>Adresse complète, telle qu'elle s'affiche et s'enregistre.</summary>
    public static string EcrireAdresse(Uri serveur) => "https://" + serveur.Authority + serveur.AbsolutePath.TrimEnd('/');

    // Même règle dans Dépano S (ServeurAidant.kt).
    [GeneratedRegex(@"\A(?:https://|wss://)?((?:[a-z0-9-]+\.)+[a-z0-9-]+(?::[0-9]{1,5})?(?:/[a-z0-9._~-]+)*/?)\z", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex Forme();
}
