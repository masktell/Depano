using System.Net;
using System.Net.WebSockets;
using System.Text;

namespace Depano.Seance;

/// <summary>Messages texte échangés avec le serveur. Envoyer lève IOException si la liaison est perdue.</summary>
public interface ILiaison : IAsyncDisposable
{
    Task Envoyer(string message, CancellationToken arret);

    /// <summary>Renvoie null quand la liaison est fermée.</summary>
    Task<string?> Recevoir(CancellationToken arret);

    /// <summary>Ferme la liaison dès que le PC change de réseau, sans attendre de constater sa perte.</summary>
    void SuivreReseau() { }
}

public enum MotifFin { Expire, TropDErreurs, ServeurRefuse, ServeurInjoignable }

/// <summary>Le code affiché n'est plus utilisable, ou n'a pas pu être obtenu.</summary>
public sealed class FinDuCodeException(MotifFin motif, Exception? cause = null) : Exception(motif.ToString(), cause)
{
    public MotifFin Motif => motif;
}

public sealed class LiaisonServeur : ILiaison
{
    private const int TailleMaximum = 64 * 1024;
    private const int CodeExpire = 4004;
    // Une coupure silencieuse est constatée en 15 secondes au plus : il en reste assez pour revenir.
    private static readonly TimeSpan Surveillance = TimeSpan.FromSeconds(5);
    private readonly ClientWebSocket _socket = new();
    private RouteInternet? _route;

    private LiaisonServeur(TimeSpan surveillance)
    {
        _socket.Options.CollectHttpResponseDetails = true;
        _socket.Options.KeepAliveInterval = surveillance;
        _socket.Options.KeepAliveTimeout = 2 * surveillance;
    }

    /// <summary>Demande un code. <paramref name="serveur"/> est une adresse ws:// ou wss://.</summary>
    public static Task<ILiaison> Ouvrir(Uri serveur, CancellationToken arret) =>
        Ouvrir(serveur, Surveillance, arret);

    /// <summary>
    /// Revient dans une salle après une coupure. Le motif <see cref="MotifFin.Expire"/> signifie que
    /// la salle n'existe plus.
    /// </summary>
    public static Task<ILiaison> Rejoindre(Uri serveur, string code, string billet,
        CancellationToken arret) => Relier(Route(serveur, $"pc/{code}"), billet, Surveillance, arret);

    internal static Task<ILiaison> Ouvrir(Uri serveur, TimeSpan surveillance,
        CancellationToken arret) => Relier(Route(serveur, "pc"), null, surveillance, arret);

    /// <summary>Le serveur peut se trouver dans un sous-dossier.</summary>
    internal static Uri Route(Uri serveur, string chemin) => new($"{serveur.AbsoluteUri.TrimEnd('/')}/{chemin}");

    private static async Task<ILiaison> Relier(Uri adresse, string? billet, TimeSpan surveillance,
        CancellationToken arret)
    {
        var liaison = new LiaisonServeur(surveillance);
        if (billet is not null) liaison._socket.Options.SetRequestHeader("Depano-Billet", billet);
        try
        {
            await liaison._socket.ConnectAsync(adresse, arret);
            return liaison;
        }
        catch (Exception e)
        {
            var motif = liaison._socket.HttpStatusCode switch
            {
                HttpStatusCode.NotFound when billet is not null => MotifFin.Expire,
                // Un site répond à cette adresse, mais ce n'est pas un serveur de Dépano.
                >= HttpStatusCode.OK and < HttpStatusCode.InternalServerError and not HttpStatusCode.TooManyRequests => MotifFin.ServeurRefuse,
                _ => MotifFin.ServeurInjoignable,
            };
            liaison._socket.Dispose();
            if (e is WebSocketException) throw new FinDuCodeException(motif, e);
            throw;
        }
    }

    public void SuivreReseau() => _route ??= new RouteInternet(_socket.Abort);

    public async Task Envoyer(string message, CancellationToken arret)
    {
        try
        {
            await _socket.SendAsync(Encoding.UTF8.GetBytes(message), WebSocketMessageType.Text, true, arret);
        }
        catch (Exception e) when (EstPerdue(e, arret))
        {
            throw new IOException("Liaison perdue", e);
        }
    }

    public async Task<string?> Recevoir(CancellationToken arret)
    {
        var tampon = new byte[TailleMaximum];
        var taille = 0;
        try
        {
            while (taille < tampon.Length)
            {
                var r = await _socket.ReceiveAsync(tampon.AsMemory(taille), arret);
                if (r.MessageType == WebSocketMessageType.Close)
                    return (int?)_socket.CloseStatus == CodeExpire ? throw new FinDuCodeException(MotifFin.Expire) : null;
                taille += r.Count;
                if (r.EndOfMessage) return Encoding.UTF8.GetString(tampon, 0, taille);
            }
        }
        catch (Exception e) when (EstPerdue(e, arret))
        {
        }
        return null;
    }

    /// <summary>Sans réponse aux signes de vie, .NET signale une annulation que personne n'a demandée.</summary>
    private static bool EstPerdue(Exception e, CancellationToken arret) =>
        e is WebSocketException or InvalidOperationException
        || (e is OperationCanceledException && !arret.IsCancellationRequested);

    public async ValueTask DisposeAsync()
    {
        _route?.Dispose();
        try
        {
            using var limite = new CancellationTokenSource(TimeSpan.FromSeconds(2));
            if (_socket.State is WebSocketState.Open or WebSocketState.CloseReceived)
                await _socket.CloseOutputAsync(WebSocketCloseStatus.NormalClosure, null, limite.Token);
        }
        catch (Exception e) when (e is WebSocketException or OperationCanceledException or InvalidOperationException)
        {
        }
        _socket.Dispose();
    }
}
