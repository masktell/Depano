using System.Security.Cryptography;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;

namespace Depano.Seance;

/// <summary>Échange avec l'autre appareil, déjà vérifié.</summary>
public interface ILiaisonPair : IAsyncDisposable
{
    /// <summary>
    /// Lève ArgumentException pour un message trop long, IOException pendant une coupure. Un message
    /// refusé n'est jamais envoyé plus tard.
    /// </summary>
    Task Envoyer(MessageRecu message, CancellationToken arret);

    /// <summary>Renvoie null quand la liaison ne peut plus reprendre.</summary>
    Task<MessageRecu?> Recevoir(CancellationToken arret);
}

/// <summary>
/// Liaison dont l'autre appareil est vérifié. Le serveur ne voit que des messages chiffrés. Après une
/// coupure, elle revient seule pendant 60 secondes, puis annonce <see cref="Retablie"/>. La libérer
/// termine la séance pour les deux appareils. <paramref name="secours"/> est l'adresse à utiliser si les
/// appareils ne se joignent pas directement.
/// </summary>
public sealed partial class LiaisonReprenable(ILiaison liaison, byte[] cleCommune, bool cotePc,
    Func<string, CancellationToken, Task<ILiaison>>? rejoindre = null, TimeProvider? horloge = null, Uri? secours = null) : ILiaisonPair
{
    private const int TailleAlea = 32;
    private static readonly TimeSpan DureeRetour = TimeSpan.FromSeconds(60);
    private static readonly TimeSpan PauseEntreEssais = TimeSpan.FromSeconds(2);
    private static readonly TimeSpan DureeEssai = TimeSpan.FromSeconds(10);
    private static readonly TimeSpan EnvoiFin = TimeSpan.FromSeconds(2);

    private readonly TimeProvider _horloge = horloge ?? TimeProvider.System;
    private readonly SemaphoreSlim _acces = new(1);
    private readonly CancellationTokenSource _fin = new();
    private ILiaison _liaison = liaison;
    // Null pendant une coupure, jusqu'au renouvellement des clés.
    private CanalChiffre? _canal = new(cleCommune, cotePc);
    private string? _billet;
    private (int Numero, byte[] Alea)? _attendu;
    private long? _dernierRetour;

    public async Task Envoyer(MessageRecu message, CancellationToken arret)
    {
        var clair = message is DemanderRelais ? null : Negociation.Ecrire(message);
        // Le chiffrement et l'envoi vont ensemble : l'autre appareil attend les messages dans l'ordre.
        await _acces.WaitAsync(arret);
        try
        {
            if (_canal is null) throw new IOException("Liaison coupée");
            await _liaison.Envoyer(clair is null
                ? """{"t":"relais"}"""
                : Messages.Pair(new JsonObject { ["e"] = "c", ["d"] = _canal.Chiffrer(clair) }), arret);
        }
        catch (VerificationException e)
        {
            throw new IOException("Liaison fermée", e);
        }
        finally
        {
            _acces.Release();
        }
    }

    public async Task<MessageRecu?> Recevoir(CancellationToken arret)
    {
        if (rejoindre is not null) _liaison.SuivreReseau();
        while (!_fin.IsCancellationRequested)
        {
            string? message;
            try
            {
                message = await _liaison.Recevoir(arret);
            }
            catch (FinDuCodeException)
            {
                return null; // le serveur ferme toute liaison après 12 heures
            }
            if (message is null)
            {
                if (!await Revenir(arret)) return null;
                continue;
            }

            var (type, m) = Messages.Lire(message);
            switch (type)
            {
                case "billet":
                    _billet = Messages.Texte(m, "b");
                    break;
                case "relais" when Negociation.LireRelais(m) is { } relais:
                    return secours is not null && Messages.Texte(m, "secours") is { } jeton && Jeton().IsMatch(jeton)
                        ? relais with { Secours = new Secours(secours, jeton) } : relais;
                case "depart":
                    await Couper(null);
                    break;
                case "retour" when Messages.Entier(m, "n") is { } numero:
                    await ProposerAlea(numero, arret);
                    break;
                case "pair" when Messages.Texte(m, "e") == "r":
                    if (await Renouveler(m)) return new Retablie();
                    break;
                // Chiffré avant la coupure, un message arrivé après n'est plus lisible.
                case "pair" when _canal is not null:
                    try
                    {
                        if (Negociation.Lire(_canal.Dechiffrer(Messages.Texte(m, "d") ?? "")) is { } recu) return recu;
                    }
                    catch (VerificationException)
                    {
                        await DisposeAsync();
                    }
                    break;
            }
        }
        return null;
    }

    /// <summary>Renvoie false si le retour est impossible ou refusé.</summary>
    private async Task<bool> Revenir(CancellationToken arret)
    {
        await Couper(null);
        if (_billet is null || rejoindre is null) return false;
        using var limite = new CancellationTokenSource(DureeRetour, _horloge);
        using var fin = CancellationTokenSource.CreateLinkedTokenSource(limite.Token, _fin.Token, arret);
        try
        {
            // Un serveur qui accepte puis coupe aussitôt n'est pas sollicité en boucle.
            if (_dernierRetour is { } dernier && _horloge.GetElapsedTime(dernier) < PauseEntreEssais)
                await Task.Delay(PauseEntreEssais, _horloge, fin.Token);
            while (true)
            {
                fin.Token.ThrowIfCancellationRequested();
                using var essai = new CancellationTokenSource(DureeEssai, _horloge);
                using var arretEssai = CancellationTokenSource.CreateLinkedTokenSource(essai.Token, fin.Token);
                try
                {
                    return await Installer(await rejoindre(_billet, arretEssai.Token));
                }
                catch (FinDuCodeException e) when (e.Motif == MotifFin.ServeurInjoignable)
                {
                }
                catch (FinDuCodeException)
                {
                    return false;
                }
                catch (OperationCanceledException) when (!fin.IsCancellationRequested)
                {
                }
                await Task.Delay(PauseEntreEssais, _horloge, fin.Token);
            }
        }
        catch (OperationCanceledException) when (!arret.IsCancellationRequested)
        {
            return false;
        }
    }

    private async Task<bool> Installer(ILiaison nouvelle)
    {
        await _acces.WaitAsync();
        try
        {
            if (!_fin.IsCancellationRequested)
            {
                await _liaison.DisposeAsync();
                _liaison = nouvelle;
                _dernierRetour = _horloge.GetTimestamp();
                return true;
            }
        }
        finally
        {
            _acces.Release();
        }
        await Terminer(nouvelle);
        return false;
    }

    [GeneratedRegex("^[0-9a-f]{64}$", RegexOptions.CultureInvariant)]
    private static partial Regex Jeton();

    private async Task ProposerAlea(int numero, CancellationToken arret)
    {
        var alea = RandomNumberGenerator.GetBytes(TailleAlea);
        await Couper((numero, alea));
        try
        {
            await _liaison.Envoyer(Messages.Pair(new JsonObject
            {
                ["e"] = "r", ["n"] = numero, ["a"] = Convert.ToBase64String(alea),
            }), arret);
        }
        catch (IOException)
        {
            // La réception constate la perte.
        }
    }

    /// <summary>Un aléa ne sert qu'une fois : répété, il ferait resservir une clé.</summary>
    private async Task<bool> Renouveler(JsonObject? m)
    {
        if (_attendu is not { } attendu || Messages.Entier(m, "n") != attendu.Numero) return false;
        var alea = new byte[TailleAlea];
        if (!Convert.TryFromBase64String(Messages.Texte(m, "a") ?? "", alea, out var taille) || taille != TailleAlea)
            return false;
        await _acces.WaitAsync();
        try
        {
            if (_fin.IsCancellationRequested) return false;
            _attendu = null;
            _canal = cotePc
                ? CanalChiffre.Renouveler(cleCommune, attendu.Alea, alea, cotePc)
                : CanalChiffre.Renouveler(cleCommune, alea, attendu.Alea, cotePc);
            return true;
        }
        finally
        {
            _acces.Release();
        }
    }

    private async Task Couper((int, byte[])? attendu)
    {
        await _acces.WaitAsync();
        _canal?.Dispose();
        _canal = null;
        _attendu = attendu;
        _acces.Release();
    }

    public async ValueTask DisposeAsync()
    {
        if (_fin.IsCancellationRequested) return;
        await _fin.CancelAsync();
        await Couper(null);
        await Terminer(_liaison);
    }

    private static async Task Terminer(ILiaison liaison)
    {
        try
        {
            using var limite = new CancellationTokenSource(EnvoiFin);
            await liaison.Envoyer("""{"t":"fin"}""", limite.Token);
        }
        catch (Exception e) when (e is IOException or OperationCanceledException)
        {
        }
        await liaison.DisposeAsync();
    }
}
