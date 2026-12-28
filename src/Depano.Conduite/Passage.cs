using System.ComponentModel;
using System.Diagnostics;
using System.IO.Pipes;
using System.Runtime.InteropServices;
using System.Security.AccessControl;
using System.Security.Cryptography;
using System.Security.Principal;
using Depano.Distance;
using Depano.Seance;
using Microsoft.Win32.SafeHandles;

namespace Depano.Conduite;

/// <summary>Programme prêt à poursuivre la séance. Le libérer l'arrête.</summary>
public interface IAgentRelie : IAsyncDisposable
{
    /// <summary>Lève IOException si l'agent disparaît.</summary>
    Task<FinSeance> Poursuivre(ILiaisonPair liaison, Depart depart, Action redemarrer, Action<bool> coupure, CancellationToken arret);
}

public interface IPassage
{
    /// <summary>
    /// Demande au parent les droits administrateur, sans limite de temps. Renvoie null s'il refuse, lève
    /// IOException si le programme ne démarre pas.
    /// </summary>
    Task<IAgentRelie?> Demander(nint fenetre, CancellationToken arret);
}

/// <summary>Relance Dépano en administrateur et s'y relie par un canal nommé.</summary>
public sealed class Passage : IPassage
{
    private const int RefusDuParent = 1223;
    private static readonly TimeSpan AttenteAgent = TimeSpan.FromSeconds(12);
    private static readonly TimeSpan ArretAgent = TimeSpan.FromSeconds(5);
    private readonly Func<string, nint, Process?> _lancer;

    public Passage() : this(LancerEnAdministrateur) { }

    /// <summary><paramref name="lancer"/> renvoie null si le parent refuse.</summary>
    internal Passage(Func<string, nint, Process?> lancer) => _lancer = lancer;

    public async Task<IAgentRelie?> Demander(nint fenetre, CancellationToken arret)
    {
        // Le nom imprévisible empêche un autre programme de prendre la place à l'avance.
        var nom = $"Depano-{Convert.ToHexString(RandomNumberGenerator.GetBytes(16))}";
        using var identite = WindowsIdentity.GetCurrent();
        var canal = NamedPipeServerStreamAcl.Create(nom, PipeDirection.InOut, 1, PipeTransmissionMode.Byte,
            PipeOptions.Asynchronous | PipeOptions.FirstPipeInstance, 0, 0, DroitsCanal(identite.User!));
        Process? processus = null;
        try
        {
            processus = await Task.Factory.StartNew(() => _lancer(nom, fenetre), CancellationToken.None,
                TaskCreationOptions.LongRunning, TaskScheduler.Default);
            if (processus is null)
            {
                await canal.DisposeAsync();
                return null;
            }
            using var limite = CancellationTokenSource.CreateLinkedTokenSource(arret);
            limite.CancelAfter(AttenteAgent);
            _ = processus.WaitForExitAsync(limite.Token).ContinueWith(_ => limite.Cancel(), limite.Token,
                TaskContinuationOptions.OnlyOnRanToCompletion, TaskScheduler.Default);
            while (true)
            {
                await canal.WaitForConnectionAsync(limite.Token);
                if (GetNamedPipeClientProcessId(canal.SafePipeHandle, out var client) && client == processus.Id)
                    return new AgentRelie(canal, processus);
                canal.Disconnect();
            }
        }
        catch (Exception e)
        {
            // Sans canal, l'agent s'arrête de lui-même.
            await canal.DisposeAsync();
            processus?.Dispose();
            if (e is OperationCanceledException && !arret.IsCancellationRequested) throw new IOException("L'agent ne s'est pas relié", e);
            throw;
        }
    }

    internal static PipeSecurity DroitsCanal(SecurityIdentifier utilisateur)
    {
        var droits = new PipeSecurity();
        droits.SetAccessRuleProtection(isProtected: true, preserveInheritance: false);
        droits.AddAccessRule(new PipeAccessRule(new SecurityIdentifier(WellKnownSidType.NetworkSid, null),
            PipeAccessRights.FullControl, AccessControlType.Deny));
        droits.AddAccessRule(new PipeAccessRule(utilisateur, PipeAccessRights.FullControl, AccessControlType.Allow));
        // Sur un compte ordinaire, l'agent tourne sous le compte administrateur saisi par le parent.
        droits.AddAccessRule(new PipeAccessRule(new SecurityIdentifier(WellKnownSidType.BuiltinAdministratorsSid, null),
            PipeAccessRights.ReadWrite, AccessControlType.Allow));
        return droits;
    }

    private static Process? LancerEnAdministrateur(string canal, nint fenetre)
    {
        try
        {
            return Process.Start(new ProcessStartInfo(Environment.ProcessPath!, ["agent", canal, Environment.ProcessId.ToString()])
            {
                UseShellExecute = true, Verb = "runas", WindowStyle = ProcessWindowStyle.Hidden,
                ErrorDialog = false, ErrorDialogParentHandle = fenetre,
            }) ?? throw new IOException("Aucun programme lancé");
        }
        catch (Win32Exception e) when (e.NativeErrorCode == RefusDuParent)
        {
            return null;
        }
        catch (Win32Exception e)
        {
            throw new IOException("Lancement impossible", e);
        }
    }

    private sealed class AgentRelie(NamedPipeServerStream canal, Process processus) : IAgentRelie
    {
        public Task<FinSeance> Poursuivre(ILiaisonPair liaison, Depart depart, Action redemarrer, Action<bool> coupure,
            CancellationToken arret) =>
            new PontAgent(canal, canal) { Redemarrer = redemarrer, Coupure = coupure }.Executer(liaison, depart, arret);

        public async ValueTask DisposeAsync()
        {
            await canal.DisposeAsync();
            using (processus)
            {
                await processus.WaitForExitAsync().WaitAsync(ArretAgent).ConfigureAwait(ConfigureAwaitOptions.SuppressThrowing);
            }
        }
    }

    [DllImport("kernel32.dll"), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool GetNamedPipeClientProcessId(SafePipeHandle canal, out int processus);
}
