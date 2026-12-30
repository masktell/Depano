using System.Buffers.Binary;
using System.Net;
using System.Net.Sockets;
using System.Net.WebSockets;
using System.Threading.Channels;
using Depano.Seance;
using Depano.Systeme;

namespace Depano.Distance;

/// <summary>
/// Fait passer les paquets de WebRTC par le serveur quand les deux appareils ne se joignent pas directement,
/// par exemple à travers un VPN. WebRTC lui parle comme à une adresse de ce PC et chiffre tout ce qui y passe.
/// Le tunnel se rouvre seul après une coupure, jusqu'à sa libération.
/// </summary>
internal sealed class TunnelSecours : IAsyncDisposable
{
    private const int TaillePaquet = 2048;
    /// <summary>Taille d'un envoi, sous la limite de 64 Kio du serveur.</summary>
    private const int TailleEnvoi = 48 * 1024;
    /// <summary>Au-delà, le réseau ne suit plus : des paquets sont perdus, comme sur une liaison directe.</summary>
    private const int AttenteMaximum = 256 * 1024;
    // Regroupés, les paquets consomment beaucoup moins l'offre gratuite du serveur.
    private static readonly TimeSpan Regroupement = TimeSpan.FromMilliseconds(15);
    private static readonly TimeSpan PauseEntreEssais = TimeSpan.FromSeconds(1);
    private static readonly TimeSpan DureeEssai = TimeSpan.FromSeconds(10);

    private readonly Secours _secours;
    private readonly Socket _prise = new(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp);
    private readonly Channel<byte[]> _envois = Channel.CreateUnbounded<byte[]>();
    private readonly TaskCompletionSource _pret = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private readonly CancellationTokenSource _arret = new();
    private readonly Task _travail;
    private readonly IPEndPoint _ici;
    private volatile IPEndPoint? _webRtc;
    private int _enAttente;

    public TunnelSecours(Secours secours)
    {
        _secours = secours;
        _prise.ReceiveBufferSize = _prise.SendBufferSize = 1024 * 1024;
        _prise.Bind(new IPEndPoint(Plateforme.AdresseLocale(), 0));
        _ici = (IPEndPoint)_prise.LocalEndPoint!;
        // Sans cela, Windows signale la fermeture de la prise d'en face comme une erreur de réception.
        if (OperatingSystem.IsWindows())
        {
            const int signalerFermeture = unchecked((int)0x9800000C);
            _prise.IOControl(signalerFermeture, [0, 0, 0, 0], null);
        }
        _travail = Task.WhenAll(Task.Factory.StartNew(Regrouper, TaskCreationOptions.LongRunning), Relier());
    }

    /// <summary>Terminée quand le serveur a accepté la liaison.</summary>
    public Task Pret => _pret.Task;

    /// <summary>L'autre appareil, vu de WebRTC. Sa priorité est la plus basse.</summary>
    public string Candidat => $"candidate:1 1 udp 1 {_ici.Address} {_ici.Port} typ relay raddr 0.0.0.0 rport 0";

    /// <summary>Chaque paquet est précédé de sa taille, sur deux octets.</summary>
    private void Regrouper()
    {
        var envoi = new byte[TailleEnvoi];
        try
        {
            while (true)
            {
                var taille = 0;
                var debut = 0L;
                do
                {
                    EndPoint source = new IPEndPoint(IPAddress.Any, 0);
                    var recus = _prise.ReceiveFrom(envoi, taille + 2, TaillePaquet, SocketFlags.None, ref source);
                    if (taille == 0) debut = Environment.TickCount64;
                    // Seul WebRTC, sur ce PC, a quelque chose à envoyer ici.
                    if (!((IPEndPoint)source).Address.Equals(_ici.Address)) continue;
                    _webRtc = (IPEndPoint)source;
                    BinaryPrimitives.WriteUInt16BigEndian(envoi.AsSpan(taille), (ushort)recus);
                    taille += 2 + recus;
                } while (taille + 2 + TaillePaquet <= TailleEnvoi && Reste(debut) is var reste && reste > TimeSpan.Zero
                         && _prise.Poll(reste, SelectMode.SelectRead));
                if (taille == 0 || Volatile.Read(ref _enAttente) + taille > AttenteMaximum) continue;
                Interlocked.Add(ref _enAttente, taille);
                _envois.Writer.TryWrite(envoi.AsSpan(0, taille).ToArray());
            }
        }
        catch (Exception e) when (e is SocketException or ObjectDisposedException)
        {
        }
    }

    private static TimeSpan Reste(long debut) => Regroupement - TimeSpan.FromMilliseconds(Environment.TickCount64 - debut);

    private async Task Relier()
    {
        while (!_arret.IsCancellationRequested)
        {
            try
            {
                using var socket = new ClientWebSocket();
                socket.Options.SetRequestHeader("Depano-Billet", _secours.Jeton);
                socket.Options.KeepAliveInterval = TimeSpan.FromSeconds(3);
                socket.Options.KeepAliveTimeout = TimeSpan.FromSeconds(6);
                using (var essai = CancellationTokenSource.CreateLinkedTokenSource(_arret.Token))
                {
                    essai.CancelAfter(DureeEssai);
                    await socket.ConnectAsync(_secours.Adresse, essai.Token);
                }
                using var route = new RouteInternet(socket.Abort);
                _pret.TrySetResult();
                using var fin = CancellationTokenSource.CreateLinkedTokenSource(_arret.Token);
                var fils = new[] { Envoyer(socket, fin.Token), Recevoir(socket, fin.Token) };
                await Task.WhenAny(fils);
                await fin.CancelAsync();
                await Task.WhenAll(fils);
            }
            catch (Exception e) when (e is WebSocketException or OperationCanceledException or InvalidOperationException or IOException)
            {
            }
            await Task.Delay(PauseEntreEssais, _arret.Token).ConfigureAwait(ConfigureAwaitOptions.SuppressThrowing);
        }
    }

    private async Task Envoyer(ClientWebSocket socket, CancellationToken arret)
    {
        await foreach (var paquets in _envois.Reader.ReadAllAsync(arret))
        {
            Interlocked.Add(ref _enAttente, -paquets.Length);
            await socket.SendAsync(paquets, WebSocketMessageType.Binary, true, arret);
        }
    }

    private async Task Recevoir(ClientWebSocket socket, CancellationToken arret)
    {
        var recus = new byte[64 * 1024];
        while (true)
        {
            var taille = 0;
            ValueWebSocketReceiveResult r;
            do
            {
                r = await socket.ReceiveAsync(recus.AsMemory(taille), arret);
                if (r.MessageType != WebSocketMessageType.Binary) return;
                taille += r.Count;
            } while (!r.EndOfMessage && taille < recus.Length);
            if (!r.EndOfMessage) return;
            Distribuer(recus.AsSpan(0, taille));
        }
    }

    private void Distribuer(ReadOnlySpan<byte> recus)
    {
        if (_webRtc is not { } webRtc) return;
        while (recus.Length >= 2)
        {
            var taille = BinaryPrimitives.ReadUInt16BigEndian(recus);
            recus = recus[2..];
            if (taille == 0 || taille > recus.Length) return;
            try
            {
                _prise.SendTo(recus[..taille], SocketFlags.None, webRtc);
            }
            catch (Exception e) when (e is SocketException or ObjectDisposedException)
            {
                return;
            }
            recus = recus[taille..];
        }
    }

    public async ValueTask DisposeAsync()
    {
        await _arret.CancelAsync();
        _prise.Dispose();
        await _travail;
        _arret.Dispose();
    }
}
