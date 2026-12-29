using System.Text.Json.Nodes;
using System.Text.RegularExpressions;

namespace Depano.Seance;

/// <summary>
/// Affiche un code et attend l'aidant. La durée du code et le nombre d'essais sont tenus ici :
/// le serveur n'est pas digne de confiance. <paramref name="rejoindre"/> reçoit le code et le billet qui
/// permettent de revenir après une coupure. <paramref name="serveur"/> permet aux appareils de passer par lui
/// quand ils ne se joignent pas directement.
/// </summary>
public sealed partial class AttenteAidant(ILiaison liaison, MotDePasseAidant motDePasse, TimeProvider horloge,
    Func<string, string, CancellationToken, Task<ILiaison>>? rejoindre = null, Uri? serveur = null)
{
    private const int EssaisMaximum = 3;
    private static readonly TimeSpan DureeCode = TimeSpan.FromMinutes(5);
    private static readonly TimeSpan AttenteServeur = TimeSpan.FromSeconds(30);

    private string _code = "";
    private int _erreurs;
    private Verification? _verification;
    private string _attendu = "";

    /// <summary>Lève FinDuCodeException quand le code ne peut plus servir. La liaison est alors fermée.</summary>
    public async Task<LiaisonReprenable> Attendre(Action<string> afficherCode, CancellationToken arret)
    {
        try
        {
            _code = await Limiter(AttenteServeur, MotifFin.ServeurInjoignable, RecevoirCode, arret);
            afficherCode(_code);
            return await Limiter(DureeCode, MotifFin.Expire, Verifier, arret);
        }
        catch (Exception e)
        {
            await liaison.DisposeAsync();
            if (e is IOException) throw new FinDuCodeException(MotifFin.ServeurInjoignable, e);
            throw;
        }
    }

    private async Task<T> Limiter<T>(TimeSpan duree, MotifFin motif, Func<CancellationToken, Task<T>> action,
        CancellationToken arret)
    {
        using var limite = new CancellationTokenSource(duree, horloge);
        using var fin = CancellationTokenSource.CreateLinkedTokenSource(limite.Token, arret);
        try
        {
            return await action(fin.Token);
        }
        catch (OperationCanceledException e) when (limite.IsCancellationRequested && !arret.IsCancellationRequested)
        {
            throw new FinDuCodeException(motif, e);
        }
    }

    private async Task<string> RecevoirCode(CancellationToken fin)
    {
        var (type, m) = await Suivant(fin);
        return type == "code" && Messages.Texte(m, "code") is { } code && SixChiffres().IsMatch(code)
            ? code
            : throw new FinDuCodeException(MotifFin.ServeurInjoignable);
    }

    private async Task<LiaisonReprenable> Verifier(CancellationToken fin)
    {
        while (true)
        {
            var (type, m) = await Suivant(fin);
            fin.ThrowIfCancellationRequested();
            switch (type)
            {
                case "arrivee":
                    Recommencer();
                    await EnvoyerPair(new JsonObject
                    {
                        ["e"] = "sel",
                        ["sel"] = Convert.ToBase64String(motDePasse.Sel),
                        ["reste"] = EssaisMaximum - _erreurs,
                    }, fin);
                    break;
                case "depart":
                    _verification = null;
                    break;
                case "pair" when _verification is not null:
                    if (await Avancer(m, fin) is { } verifiee) return verifiee;
                    break;
            }
        }
    }

    /// <summary>Traite un message du téléphone. Tout message refusé compte comme un essai.</summary>
    private async Task<LiaisonReprenable?> Avancer(JsonObject? m, CancellationToken fin)
    {
        var v = _verification!;
        string reponse;
        try
        {
            if (m is null || Messages.Texte(m, "e") != _attendu) throw new VerificationException("Message inattendu");
            var message = Relire(m);
            switch (_attendu)
            {
                case "tour1":
                    v.RecevoirTour1(message);
                    (reponse, _attendu) = (v.Tour1(), "tour2");
                    break;
                case "tour2":
                    v.RecevoirTour2(message);
                    (reponse, _attendu) = (v.Tour2(), "tour3");
                    break;
                default:
                    // Le PC ne confirme qu'après avoir vérifié le téléphone.
                    v.RecevoirTour3(message);
                    fin.ThrowIfCancellationRequested();
                    await liaison.Envoyer(Messages.Pair(v.Tour3()), fin);
                    await liaison.Envoyer("""{"t":"verifie"}""", fin);
                    return new LiaisonReprenable(liaison, v.CleCommune(), cotePc: true,
                        rejoindre is null ? null : (billet, arret) => rejoindre(_code, billet, arret), horloge,
                        serveur is null ? null : LiaisonServeur.Route(serveur, $"secours/pc/{_code}"));
            }
        }
        catch (VerificationException)
        {
            _erreurs++;
            var reste = EssaisMaximum - _erreurs;
            await EnvoyerPair(new JsonObject { ["e"] = "refus", ["reste"] = reste }, fin);
            if (reste == 0) throw new FinDuCodeException(MotifFin.TropDErreurs);
            Recommencer();
            return null;
        }
        await liaison.Envoyer(Messages.Pair(reponse), fin);
        return null;
    }

    private static string Relire(JsonObject m)
    {
        try
        {
            return m.ToJsonString();
        }
        catch (Exception e) when (Messages.EstIllisible(e))
        {
            throw new VerificationException("Message illisible", e);
        }
    }

    private void Recommencer()
    {
        _verification = new Verification(Verification.Pc, Verification.Aidant, motDePasse.Secret(_code));
        _attendu = "tour1";
    }

    private Task EnvoyerPair(JsonObject m, CancellationToken fin) => liaison.Envoyer(Messages.Pair(m), fin);

    private async Task<(string? Type, JsonObject? Contenu)> Suivant(CancellationToken fin) =>
        await liaison.Recevoir(fin) is { } message
            ? Messages.Lire(message)
            : throw new FinDuCodeException(MotifFin.ServeurInjoignable);

    [GeneratedRegex(@"\A[0-9]{6}\z")]
    private static partial Regex SixChiffres();
}
