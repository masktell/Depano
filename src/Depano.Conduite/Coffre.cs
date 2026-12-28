using System.Security.Cryptography;
using System.Text.Json.Nodes;
using Depano.Seance;

namespace Depano.Conduite;

public enum ResultatMotDePasse { Enregistre, AncienErrone, EcritureImpossible }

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
    /// Des réglages déjà enregistrés ne se changent qu'avec l'ancien mot de passe, gardé si <paramref name="nouveau"/>
    /// est null. Dure environ une seconde.
    /// </summary>
    public ResultatMotDePasse Definir(Uri serveur, string? ancien, string? nouveau)
    {
        var actuel = Lire()?.MotDePasse;
        if (actuel is not null
            && (ancien is null || !CryptographicOperations.FixedTimeEquals(MotDePasseAidant.Deriver(ancien, actuel.Sel), actuel.Cle)))
            return ResultatMotDePasse.AncienErrone;
        var cree = nouveau is null && actuel is not null ? actuel : MotDePasseAidant.Creer(nouveau ?? "");
        try
        {
            Directory.CreateDirectory(Path.GetDirectoryName(fichier)!);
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
}
