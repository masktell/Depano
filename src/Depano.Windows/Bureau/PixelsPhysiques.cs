using global::Windows.Win32;
using global::Windows.Win32.UI.HiDpi;

namespace Depano.Windows.Bureau;

internal static class PixelsPhysiques
{
    /// <summary>Fait travailler le fil appelant en pixels réels, quelle que soit la mise à l'échelle.</summary>
    public static void Activer() => PInvoke.SetThreadDpiAwarenessContext(
        new DPI_AWARENESS_CONTEXT((nint)(-4))); // PerMonitorV2
}
