using Depano.Commun;
using System.Runtime.CompilerServices;
using System.Runtime.InteropServices;
using Depano.Windows.Bureau;
using Depano.Windows.Entrees;
using global::Windows.Win32;
using global::Windows.Win32.Foundation;
using global::Windows.Win32.Graphics.Gdi;

namespace Depano.Windows.Capture;

/// <summary>Écrans du PC, en pixels physiques.</summary>
public static class Ecrans
{
    public static unsafe IReadOnlyList<Zone> Lister()
    {
        PixelsPhysiques.Activer();
        var zones = new List<Zone>();
        var liste = GCHandle.Alloc(zones);
        try
        {
            PInvoke.EnumDisplayMonitors(default, null, &Ajouter, GCHandle.ToIntPtr(liste));
        }
        finally
        {
            liste.Free();
        }
        return Ordonner(zones);
    }

    /// <summary>Écran principal en premier, puis de gauche à droite et de haut en bas.</summary>
    internal static IReadOnlyList<Zone> Ordonner(IEnumerable<Zone> zones) =>
        [.. zones.OrderBy(z => (z.X, z.Y) != (0, 0)).ThenBy(z => z.X).ThenBy(z => z.Y)];

    [UnmanagedCallersOnly(CallConvs = [typeof(CallConvStdcall)])]
    private static unsafe BOOL Ajouter(HMONITOR ecran, HDC contexte, RECT* zone, LPARAM liste)
    {
        ((List<Zone>)GCHandle.FromIntPtr(liste).Target!).Add(
            new Zone(zone->left, zone->top, zone->right - zone->left, zone->bottom - zone->top));
        return true;
    }
}
