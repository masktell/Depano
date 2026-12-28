using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Threading.Channels;
using Depano.Distance;
using Depano.Seance;

namespace Depano.Conduite;

/// <summary>Lignes échangées entre la fenêtre et l'agent, en plus des messages de la liaison.</summary>
internal static class Lignes
{
    public const int TailleMaximum = 64 * 1024;
    public const string Perdue = """{"k":"perdue"}""";
    public const string Envoye = """{"k":"envoye"}""";
    public const string Refuse = """{"k":"refuse"}""";

    public static byte[] Octets(string ligne) => Encoding.UTF8.GetBytes(ligne + "\n");

    public static string EcrireDepart(Depart depart) =>
        new JsonObject { ["k"] = "debut", ["n"] = depart.Numero, ["ecran"] = depart.Ecran }.ToJsonString();

    public static Depart? LireDepart(string ligne) => Json.Lire(ligne, m =>
        Json.Entier(m, "n") is { } numero and > 0 && Json.Entier(m, "ecran") is { } ecran and > 0
            ? new Depart(numero, ecran, Reprise: true) : null);

    public static (string? Type, string? Fin) Lire(string ligne)
    {
        try
        {
            var m = JsonNode.Parse(ligne) as JsonObject;
            return ((string?)m?["k"], (string?)m?["f"]);
        }
        catch (Exception e) when (e is JsonException or ArgumentException or InvalidOperationException or FormatException)
        {
            return default;
        }
    }
}

/// <summary>Côté agent : la liaison tenue par la fenêtre, à travers un canal.</summary>
internal sealed class LiaisonAgent : ILiaisonPair
{
    private readonly Stream _ecriture;
    private readonly Channel<MessageRecu> _recus = Channel.CreateUnbounded<MessageRecu>();
    private readonly Channel<bool> _reponses = Channel.CreateUnbounded<bool>();
    private readonly TaskCompletionSource _entreeFermee = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private readonly TaskCompletionSource<Depart> _depart = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private readonly SemaphoreSlim _envoi = new(1), _acces = new(1);

    public LiaisonAgent(Stream lecture, Stream ecriture)
    {
        _ecriture = ecriture;
        _ = Lire(new LignesBornees(lecture, Lignes.TailleMaximum));
    }

    /// <summary>Annulée si la fenêtre ferme le canal sans confier la séance.</summary>
    public Task<Depart> Depart => _depart.Task;

    /// <summary>Terminée quand la fenêtre demande l'arrêt ou disparaît.</summary>
    public Task EntreeFermee => _entreeFermee.Task;

    public async Task Envoyer(MessageRecu message, CancellationToken arret)
    {
        var ligne = MessagesTube.Ecrire(message);
        await _envoi.WaitAsync(arret);
        try
        {
            await Ecrire(ligne);
            // Attendue jusqu'au bout : abandonnée, elle répondrait au message suivant.
            if (!await _reponses.Reader.WaitToReadAsync(CancellationToken.None) || !await _reponses.Reader.ReadAsync(CancellationToken.None))
                throw new IOException("Liaison coupée");
        }
        finally
        {
            _envoi.Release();
        }
    }

    public async Task<MessageRecu?> Recevoir(CancellationToken arret) =>
        await _recus.Reader.WaitToReadAsync(arret) ? await _recus.Reader.ReadAsync(arret) : null;

    public Task Signaler(string demande) => Ecrire(new JsonObject { ["k"] = demande }.ToJsonString());
    public Task SignalerCoupure(bool coupee) => Signaler(coupee ? "coupure" : "retour");
    public Task Finir(FinSeance fin) => Ecrire(new JsonObject { ["k"] = "fini", ["f"] = fin.ToString() }.ToJsonString());

    public ValueTask DisposeAsync() => ValueTask.CompletedTask;

    private async Task Ecrire(string ligne)
    {
        await _acces.WaitAsync();
        try
        {
            await _ecriture.WriteAsync(Lignes.Octets(ligne));
            await _ecriture.FlushAsync();
        }
        finally
        {
            _acces.Release();
        }
    }

    private async Task Lire(LignesBornees lignes)
    {
        try
        {
            while (await lignes.Lire(CancellationToken.None) is { } ligne)
            {
                switch (Lignes.Lire(ligne).Type)
                {
                    case "debut" when Lignes.LireDepart(ligne) is { } depart:
                        _depart.TrySetResult(depart);
                        break;
                    case "envoye":
                        _reponses.Writer.TryWrite(true);
                        break;
                    case "refuse":
                        _reponses.Writer.TryWrite(false);
                        break;
                    case "perdue":
                        _recus.Writer.TryComplete();
                        break;
                    default:
                        if (MessagesTube.Lire(ligne) is { } message) _recus.Writer.TryWrite(message);
                        break;
                }
            }
        }
        catch (Exception e) when (e is IOException or InvalidDataException or ObjectDisposedException)
        {
        }
        _recus.Writer.TryComplete();
        _reponses.Writer.TryComplete();
        _depart.TrySetCanceled();
        _entreeFermee.TrySetResult();
    }
}

/// <summary>Côté fenêtre : relie l'agent à la liaison.</summary>
internal sealed class PontAgent(Stream lecture, Stream ecriture)
{
    private static readonly TimeSpan ArretMaximum = TimeSpan.FromSeconds(1);
    private readonly SemaphoreSlim _acces = new(1);

    public required Action Redemarrer { get; init; }
    public required Action<bool> Coupure { get; init; }

    /// <summary>Lève IOException si l'agent disparaît ou envoie un message inconnu.</summary>
    public async Task<FinSeance> Executer(ILiaisonPair liaison, Depart depart, CancellationToken arret)
    {
        using var fin = CancellationTokenSource.CreateLinkedTokenSource(arret);
        await Ecrire(Lignes.EcrireDepart(depart));
        var descente = Descendre(liaison, fin.Token);
        try
        {
            // La lecture d'un tube ne s'interrompt pas : elle finit avec l'agent.
            return await Monter(liaison).WaitAsync(arret);
        }
        finally
        {
            await fin.CancelAsync();
            // Un agent bloqué ne lit plus son tube : l'écriture ne finira qu'avec lui.
            await Task.WhenAny(descente, Task.Delay(ArretMaximum, CancellationToken.None));
        }
    }

    private async Task<FinSeance> Monter(ILiaisonPair liaison)
    {
        var lignes = new LignesBornees(lecture, Lignes.TailleMaximum);
        try
        {
            while (await lignes.Lire(CancellationToken.None) is { } ligne)
            {
                var (type, fin) = Lignes.Lire(ligne);
                switch (type)
                {
                    case "fini" when fin != nameof(FinSeance.Cedee) && Enum.GetNames<FinSeance>().Contains(fin):
                        return Enum.Parse<FinSeance>(fin!);
                    case "coupure" or "retour":
                        Coupure(type == "coupure");
                        break;
                    case "redemarrer":
                        Redemarrer();
                        break;
                    default:
                        if (MessagesTube.Lire(ligne) is not { } message) throw new IOException("Message inconnu de l'agent");
                        await Transmettre(liaison, message);
                        break;
                }
            }
        }
        catch (InvalidDataException e)
        {
            throw new IOException("Message trop long de l'agent", e);
        }
        throw new IOException("L'agent s'est arrêté");
    }

    private async Task Transmettre(ILiaisonPair liaison, MessageRecu message)
    {
        var reponse = Lignes.Envoye;
        try
        {
            await liaison.Envoyer(message, CancellationToken.None);
        }
        catch (Exception e) when (e is IOException or ArgumentException)
        {
            reponse = Lignes.Refuse;
        }
        await Ecrire(reponse);
    }

    private async Task Descendre(ILiaisonPair liaison, CancellationToken arret)
    {
        try
        {
            while (await liaison.Recevoir(arret) is { } message) await Ecrire(MessagesTube.Ecrire(message));
            await Ecrire(Lignes.Perdue);
        }
        catch (Exception e) when (e is OperationCanceledException or IOException or ObjectDisposedException)
        {
            // Un agent disparu est constaté par la lecture.
        }
    }

    private async Task Ecrire(string ligne)
    {
        await _acces.WaitAsync();
        try
        {
            await ecriture.WriteAsync(Lignes.Octets(ligne));
            await ecriture.FlushAsync();
        }
        finally
        {
            _acces.Release();
        }
    }
}
