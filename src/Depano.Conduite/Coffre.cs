using System.Text.Json.Nodes;
using Depano.Seance;

namespace Depano.Conduite;

public enum ResultatMotDePasse { Enregistre, EcritureImpossible }

/// <summary>
/// Adresse du serveur et empreinte du mot de passe d'aidant, dans le dossier de l'utilisateur. Le mot de
/// passe lui-même n'est jamais écrit.
/// </summary>
public sealed class Coffre(string fichier)
{
    private const int TailleSel = 16;
    private const int TailleCle = 32;

    public static string Normal { get; } = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Depano", "aidant.json");

    /// <summary>Renvoie null si aucun réglage utilisable n'est enregistré.</summary>
    public Reglages? Lire()
    {
        try
        {
            return Json.Lire(File.ReadAllText(fichier), m =>
                Reglages.LireAdresse(Json.Texte(m, "serveur") ?? "") is { } serveur
                && Convert.FromBase64String(Json.Texte(m, "sel") ?? "") is { Length: TailleSel } sel
                && Convert.FromBase64String(Json.Texte(m, "derivee") ?? "") is { Length: TailleCle } derivee
                    ? new Reglages(serveur, new MotDePasseAidant(sel, derivee)) : null);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            return null;
        }
    }

    /// <summary>
    /// Le mot de passe déjà enregistré est gardé si <paramref name="nouveau"/> est null. Dure environ une seconde.
    /// </summary>
    public ResultatMotDePasse Definir(Uri serveur, string? nouveau)
    {
        var actuel = Lire()?.MotDePasse;
        var cree = nouveau is null && actuel is not null ? actuel : MotDePasseAidant.Creer(nouveau ?? "");
        try
        {
            CreerDossier(Path.GetDirectoryName(fichier)!);
            var provisoire = fichier + ".nouveau";
            File.WriteAllText(provisoire, new JsonObject
            {
                ["serveur"] = Reglages.EcrireAdresse(serveur), ["sel"] = Convert.ToBase64String(cree.Sel), ["derivee"] = Convert.ToBase64String(cree.Cle),
            }.ToJsonString());
            File.Move(provisoire, fichier, overwrite: true);
            return ResultatMotDePasse.Enregistre;
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            return ResultatMotDePasse.EcritureImpossible;
        }
    }

    /// <summary>Sous Linux, un dossier est lisible par les autres comptes si rien n'est précisé.</summary>
    private static void CreerDossier(string dossier)
    {
        if (OperatingSystem.IsWindows()) Directory.CreateDirectory(dossier);
        else Directory.CreateDirectory(dossier, UnixFileMode.UserRead | UnixFileMode.UserWrite | UnixFileMode.UserExecute);
    }
}
