using System.Diagnostics;
using Depano.Distance;
using Depano.Linux;
using Depano.Seance;

namespace Depano.Conduite;

public sealed partial class Assistance
{
    private static readonly string Accord = Path.Combine(Path.GetDirectoryName(Coffre.Normal)!, "ecran");
    private readonly Action<bool> _attendreBureau;

    /// <summary>
    /// <paramref name="reglages"/> est lu à chaque nouveau code. <paramref name="attendreBureau"/> est appelé avec
    /// « vrai » quand le bureau demande à son tour l'accord du parent, puis avec « faux ».
    /// </summary>
    public Assistance(Func<Reglages?> reglages, Action<bool> attendreBureau)
    {
        (_reglages, _attendreBureau) = (reglages, attendreBureau);
        _deroulement = new Deroulement(AttendreAidant, Conduire, TimeProvider.System);
    }

    private async Task<FinSeance> Conduire(ILiaisonPair liaison, Action<bool> coupure, CancellationToken arret)
    {
        using var fin = CancellationTokenSource.CreateLinkedTokenSource(arret);
        using var bureau = Bureau.Ouvrir(Accord);
        var seance = new SeanceReprenable(liaison, bureau.Capturer, bureau.Commander(() => _ = Task.Run(RedemarrerPc)), TimeProvider.System)
        {
            // Rien n'est caché à l'aidant : chaque programme demande lui-même le mot de passe d'administrateur.
            Droits = Droits.Admin,
        };
        seance.Coupure += coupure;
        _ = Suivre(bureau, fin);
        return await seance.Executer(fin.Token);
    }

    /// <summary>Arrête la séance si le parent refuse de partager l'écran ou arrête le partage.</summary>
    private async Task Suivre(IBureau bureau, CancellationTokenSource fin)
    {
        _attendreBureau(!bureau.Accord.IsCompleted);
        var accorde = await bureau.Accord;
        _attendreBureau(false);
        if (accorde) await bureau.Fin;
        try
        {
            await fin.CancelAsync();
        }
        catch (ObjectDisposedException)
        {
            // La séance est déjà finie.
        }
    }

    /// <summary>La séance s'arrête d'abord, pour que le téléphone soit prévenu.</summary>
    private async Task RedemarrerPc()
    {
        await Fermer();
        Process.Start(new ProcessStartInfo("systemctl", ["reboot"]))?.Dispose();
    }
}
