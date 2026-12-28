using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;

namespace Depano.Seance.Tests;

public sealed class LiaisonServeurTests : IDisposable
{
    private static readonly TimeSpan Delai = TimeSpan.FromSeconds(10);
    private readonly TcpListener _ecoute = new(IPAddress.Loopback, 0);

    public LiaisonServeurTests() => _ecoute.Start();
    public void Dispose() => _ecoute.Dispose();

    private Uri Adresse => new($"ws://127.0.0.1:{((IPEndPoint)_ecoute.LocalEndpoint).Port}");

    /// <summary>Répond à la demande de liaison, puis se tait : les signes de vie restent sans réponse.</summary>
    private async Task<TcpClient> Repondre(Func<string, string> reponse)
    {
        var client = await _ecoute.AcceptTcpClientAsync();
        var lecteur = new StreamReader(client.GetStream());
        var demande = new StringBuilder();
        while (await lecteur.ReadLineAsync() is { Length: > 0 } ligne) demande.AppendLine(ligne);
        await client.GetStream().WriteAsync(Encoding.ASCII.GetBytes(reponse(demande.ToString())));
        return client;
    }

    private static string Accepter(string demande)
    {
        var cle = demande.Split("Sec-WebSocket-Key: ")[1].Split("\r\n")[0];
        var accord = Convert.ToBase64String(SHA1.HashData(
            Encoding.ASCII.GetBytes(cle + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11")));
        return "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
            + $"Sec-WebSocket-Accept: {accord}\r\n\r\n";
    }

    [Fact]
    public async Task Serveur_qui_ne_repond_plus()
    {
        var serveur = Repondre(Accepter);
        await using var liaison = await LiaisonServeur.Ouvrir(Adresse, TimeSpan.FromMilliseconds(300), default);
        using var client = await serveur;
        Assert.Null(await liaison.Recevoir(default).WaitAsync(Delai));
        await Assert.ThrowsAsync<IOException>(() => liaison.Envoyer("{}", default));
    }

    [Fact]
    public async Task Arret_demande_pendant_la_reception()
    {
        var serveur = Repondre(Accepter);
        await using var liaison = await LiaisonServeur.Ouvrir(Adresse, default);
        using var client = await serveur;
        using var arret = new CancellationTokenSource();
        var reception = liaison.Recevoir(arret.Token);
        arret.Cancel();
        await Assert.ThrowsAnyAsync<OperationCanceledException>(() => reception.WaitAsync(Delai));
    }

    [Fact]
    public async Task Retour_avec_un_billet()
    {
        var demande = "";
        var serveur = Repondre(d => Accepter(demande = d));
        await using var liaison = await LiaisonServeur.Rejoindre(Adresse, "482915", "b1", default);
        using var client = await serveur;
        Assert.StartsWith("GET /pc/482915 ", demande);
        Assert.Contains("\r\nDepano-Billet: b1\r\n", demande);
    }

    [Theory]
    [InlineData("/famille")]
    [InlineData("/famille/")]
    public async Task Serveur_dans_un_sous_dossier(string dossier)
    {
        var demande = "";
        var serveur = Repondre(d => Accepter(demande = d));
        await using var liaison = await LiaisonServeur.Ouvrir(new Uri(Adresse, dossier), default);
        using var client = await serveur;
        Assert.StartsWith("GET /famille/pc ", demande);
    }

    [Fact]
    public async Task Salle_disparue()
    {
        var serveur = Repondre(_ => "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n");
        var e = await Assert.ThrowsAsync<FinDuCodeException>(
            () => LiaisonServeur.Rejoindre(Adresse, "482915", "b1", default).WaitAsync(Delai));
        Assert.Equal(MotifFin.Expire, e.Motif);
        (await serveur).Dispose();
    }

    [Theory]
    [InlineData("404 Not Found", MotifFin.ServeurRefuse)]
    [InlineData("401 Unauthorized", MotifFin.ServeurRefuse)]
    [InlineData("429 Too Many Requests", MotifFin.ServeurInjoignable)]
    public async Task Demande_refusee(string statut, MotifFin motif)
    {
        var serveur = Repondre(_ => $"HTTP/1.1 {statut}\r\nContent-Length: 0\r\n\r\n");
        var e = await Assert.ThrowsAsync<FinDuCodeException>(
            () => LiaisonServeur.Ouvrir(Adresse, default).WaitAsync(Delai));
        Assert.Equal(motif, e.Motif);
        (await serveur).Dispose();
    }
}
