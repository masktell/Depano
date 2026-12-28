using System.Text.Json.Nodes;
using System.Threading.Channels;

namespace Depano.Seance.Tests;

/// <summary>Remplace le serveur : le test joue le serveur et le téléphone.</summary>
internal sealed class LiaisonFictive : ILiaison
{
    private readonly Channel<string> _versPc = Channel.CreateUnbounded<string>();
    private readonly Channel<string> _duPc = Channel.CreateUnbounded<string>();

    public bool Fermee { get; private set; }

    public Task Envoyer(string message, CancellationToken arret)
    {
        if (Fermee) throw new IOException("Liaison fermée");
        _duPc.Writer.TryWrite(message);
        return Task.CompletedTask;
    }

    public async Task<string?> Recevoir(CancellationToken arret) =>
        await _versPc.Reader.WaitToReadAsync(arret) ? await _versPc.Reader.ReadAsync(arret) : null;

    public ValueTask DisposeAsync()
    {
        Fermee = true;
        _versPc.Writer.TryComplete();
        return ValueTask.CompletedTask;
    }

    public void Donner(string message) => _versPc.Writer.TryWrite(message);
    public void DonnerPair(string m) => Donner($$"""{"t":"pair","m":{{m}}}""");
    public void Couper() => _versPc.Writer.TryComplete();
    public bool Reception => _versPc.Reader.Count == 0;

    public async Task<JsonObject> MessageDuPc() => JsonNode.Parse(
        await _duPc.Reader.ReadAsync().AsTask().WaitAsync(TimeSpan.FromSeconds(20)))!.AsObject();

    public async Task<JsonObject> PairDuPc()
    {
        var message = await MessageDuPc();
        Assert.Equal("pair", (string?)message["t"]);
        return message["m"]!.AsObject();
    }

    public bool RienDuPc => _duPc.Reader.Count == 0;
}
