using System.Diagnostics;
using System.IO.Pipes;
using System.Security.AccessControl;
using System.Security.Principal;
using Depano.Distance;
using Depano.Seance;

namespace Depano.Conduite.Tests;

/// <summary>Le vrai programme et un vrai canal, avec les droits de l'utilisateur.</summary>
public class PassageTests
{
    private static readonly string Programme = Path.Combine(AppContext.BaseDirectory, "SeancePc.exe");
    private Process? _agent;

    private Passage Creer(int? parent = null, Action<string>? avant = null) => new((canal, fenetre) =>
    {
        avant?.Invoke(canal);
        var lance = Process.Start(new ProcessStartInfo(Programme,
            ["agent", canal, (parent ?? Environment.ProcessId).ToString()]) { CreateNoWindow = true })!;
        // Le passage libère le sien.
        _agent = Process.GetProcessById(lance.Id);
        _ = _agent.SafeHandle;
        return lance;
    });

    private async Task Termine(int code = 0)
    {
        await _agent!.WaitForExitAsync().WaitAsync(TimeSpan.FromSeconds(8));
        Assert.Equal(code, _agent.ExitCode);
    }

    [Fact]
    public async Task Agent_relie_puis_seance_poursuivie()
    {
        await using var agent = await Creer().Demander(0, default).WaitAsync(TimeSpan.FromSeconds(20));
        var pair = new PairFictif();
        pair.DuTelephone.Writer.TryWrite(new Relais([]));
        var pont = agent!.Poursuivre(pair, new Depart(4, 1, Reprise: true), () => { }, _ => { }, default);
        await Attente.Que(() => pair.VersTelephone.Any(m => m is Offre { Numero: 4 }), 20);
        pair.DuTelephone.Writer.TryWrite(new Fin());
        Assert.Equal(FinSeance.ArreteeParLeTelephone, await pont.WaitAsync(TimeSpan.FromSeconds(10)));
        await Termine();
    }

    [Fact]
    public async Task Agent_congedie_sans_seance()
    {
        var agent = await Creer().Demander(0, default).WaitAsync(TimeSpan.FromSeconds(20));
        await agent!.DisposeAsync();
        await Termine(code: 1);
    }

    [Fact]
    public async Task Refus_du_parent() =>
        Assert.Null(await new Passage((_, _) => null).Demander(0, default).WaitAsync(TimeSpan.FromSeconds(5)));

    [Fact]
    public async Task Autre_processus_sur_le_canal()
    {
        NamedPipeClientStream? intrus = null;
        await using var agent = await Creer(avant: canal =>
        {
            intrus = new NamedPipeClientStream(".", canal, PipeDirection.InOut, PipeOptions.Asynchronous);
            intrus.Connect(2000);
        }).Demander(0, default).WaitAsync(TimeSpan.FromSeconds(20));
        Assert.NotNull(agent);
        Assert.Equal(0, await intrus!.ReadAsync(new byte[1]).AsTask().WaitAsync(TimeSpan.FromSeconds(5)));
        intrus.Dispose();
    }

    [Fact]
    public async Task Agent_mefiant()
    {
        // Le canal appartient à un autre programme que celui annoncé.
        await using var agent = await Creer(parent: 4).Demander(0, default).WaitAsync(TimeSpan.FromSeconds(20));
        await Assert.ThrowsAsync<IOException>(() => agent!.Poursuivre(new PairFictif(), new Depart(2, 1, true), () => { }, _ => { }, default)
            .WaitAsync(TimeSpan.FromSeconds(5)));
        await Termine(code: 1);
    }

    [Fact]
    public void Droits_du_canal()
    {
        var moi = WindowsIdentity.GetCurrent().User!;
        var regles = Passage.DroitsCanal(moi).GetAccessRules(true, true, typeof(SecurityIdentifier)).Cast<PipeAccessRule>().ToList();
        Assert.Equal(new[] { "S-1-5-32-544", moi.Value }.Order(), regles.Where(r => r.AccessControlType == AccessControlType.Allow)
            .Select(r => r.IdentityReference.Value).Order());
        Assert.Contains(regles, r => r.AccessControlType == AccessControlType.Deny && r.IdentityReference.Value == "S-1-5-2");
    }
}
