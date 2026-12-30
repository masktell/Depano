using Depano.Commun;
using Depano.Linux.Wayland;
using Depano.Linux.X11;

namespace Depano.Linux;

/// <summary>Écran et commandes du PC pendant une séance.</summary>
public interface IBureau : IDisposable
{
    /// <summary>Vrai une fois l'écran accessible, faux s'il ne le sera pas.</summary>
    Task<bool> Accord { get; }

    /// <summary>Terminée si le parent arrête le partage depuis son bureau.</summary>
    Task Fin { get; }

    ICaptureEcran Capturer();
    ISortie Commander(Action? redemarrer);
}

public static class Bureau
{
    /// <summary>Sous Wayland, le bureau demande lui aussi l'accord du parent.</summary>
    public static bool Wayland { get; } =
        string.Equals(Environment.GetEnvironmentVariable("XDG_SESSION_TYPE"), "wayland", StringComparison.OrdinalIgnoreCase)
        || !string.IsNullOrEmpty(Environment.GetEnvironmentVariable("WAYLAND_DISPLAY"));

    public static IBureau Ouvrir(string fichierAccord) => Wayland ? new BureauWayland(fichierAccord) : new BureauX11();

    private sealed class BureauX11 : IBureau
    {
        private SortieX11? _sortie;

        public Task<bool> Accord { get; } = Task.FromResult(true);
        public Task Fin { get; } = Task.Delay(Timeout.Infinite);
        public ICaptureEcran Capturer() => new CaptureX11();
        public ISortie Commander(Action? redemarrer) => _sortie = new SortieX11(redemarrer);
        public void Dispose() => _sortie?.Dispose();
    }
}
