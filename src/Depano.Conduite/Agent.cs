using Depano.Commun;
using System.IO.Pipes;
using System.Runtime.InteropServices;
using System.Security.Principal;
using Depano.Distance;
using Depano.Windows.Capture;
using Depano.Windows.Entrees;
using Microsoft.Win32.SafeHandles;

namespace Depano.Conduite;

/// <summary>Rôle du programme relancé en administrateur : poursuit la séance que la fenêtre lui confie.</summary>
public static class Agent
{
    private const int AttenteCanalMs = 10_000;
    private static readonly TimeSpan ArretMaximum = TimeSpan.FromSeconds(4);

    /// <summary>Code de sortie du programme. Ne dure jamais plus longtemps que la fenêtre.</summary>
    public static async Task<int> Executer(string canal, int parent)
    {
        try
        {
            await using var tube = new NamedPipeClientStream(".", canal, PipeDirection.InOut, PipeOptions.Asynchronous,
                TokenImpersonationLevel.Anonymous);
            await tube.ConnectAsync(AttenteCanalMs);
            if (!GetNamedPipeServerProcessId(tube.SafePipeHandle, out var serveur) || serveur != parent) return 1;
            await using var liaison = new LiaisonAgent(tube, tube);
            var travail = Poursuivre(liaison);
            await Task.WhenAny(travail, liaison.EntreeFermee);
            await travail.WaitAsync(ArretMaximum);
            return 0;
        }
        catch (Exception e) when (e is IOException or OperationCanceledException or TimeoutException or UnauthorizedAccessException)
        {
            return 1;
        }
    }

    private static async Task Poursuivre(LiaisonAgent liaison)
    {
        using var arret = new CancellationTokenSource();
        _ = liaison.EntreeFermee.ContinueWith(_ => { try { arret.Cancel(); } catch (ObjectDisposedException) { } }, TaskScheduler.Default);
        var depart = await liaison.Depart;
        var seance = new SeanceReprenable(liaison, () => new CaptureEcran(),
            new SortieWindows(redemarrer: () => _ = liaison.Signaler("redemarrer")), TimeProvider.System) { Depart = depart, Droits = Droits.Admin };
        seance.Coupure += coupee => _ = liaison.SignalerCoupure(coupee);
        await liaison.Finir(await seance.Executer(arret.Token));
    }

    [DllImport("kernel32.dll"), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool GetNamedPipeServerProcessId(SafePipeHandle canal, out int processus);
}
