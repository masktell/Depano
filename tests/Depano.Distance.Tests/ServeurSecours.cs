using System.Collections.Concurrent;
using System.Net;
using System.Net.Sockets;
using System.Net.WebSockets;

namespace Depano.Distance.Tests;

/// <summary>Joue la partie du serveur qui transporte les paquets : « pc » vers « aidant » et inversement.</summary>
internal sealed class ServeurSecours : IDisposable
{
    private readonly HttpListener _ecoute = new();
    private readonly ConcurrentDictionary<string, WebSocket> _liaisons = new();
    private int _ouvertures, _messages;

    public ServeurSecours()
    {
        using (var libre = new TcpListener(IPAddress.Loopback, 0))
        {
            libre.Start();
            Adresse = new Uri($"ws://localhost:{((IPEndPoint)libre.LocalEndpoint).Port}/");
        }
        _ecoute.Prefixes.Add($"http://localhost:{Adresse.Port}/");
        _ecoute.Start();
        _ = Accepter();
    }

    public Uri Adresse { get; }
    public int Ouvertures => _ouvertures;
    public int Messages => _messages;
    public ConcurrentQueue<string?> Jetons { get; } = new();

    public void Couper()
    {
        foreach (var l in _liaisons.Values) l.Abort();
    }

    private async Task Accepter()
    {
        try
        {
            while (true) _ = Transporter(await _ecoute.GetContextAsync());
        }
        catch (Exception e) when (e is HttpListenerException or ObjectDisposedException)
        {
        }
    }

    private async Task Transporter(HttpListenerContext contexte)
    {
        var role = contexte.Request.Url!.AbsolutePath.Trim('/');
        Jetons.Enqueue(contexte.Request.Headers["Depano-Billet"]);
        var socket = (await contexte.AcceptWebSocketAsync(null)).WebSocket;
        _liaisons[role] = socket;
        Interlocked.Increment(ref _ouvertures);
        var tampon = new byte[64 * 1024];
        try
        {
            while (true)
            {
                var r = await socket.ReceiveAsync(tampon.AsMemory(), default);
                if (r.MessageType == WebSocketMessageType.Close) return;
                Interlocked.Increment(ref _messages);
                if (_liaisons.GetValueOrDefault(role == "pc" ? "aidant" : "pc") is { State: WebSocketState.Open } autre)
                    await autre.SendAsync(tampon.AsMemory(0, r.Count), r.MessageType, r.EndOfMessage, default);
            }
        }
        catch (Exception e) when (e is WebSocketException or ObjectDisposedException or InvalidOperationException)
        {
        }
    }

    public void Dispose()
    {
        Couper();
        _ecoute.Close();
    }
}
