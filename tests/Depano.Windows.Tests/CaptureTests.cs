using Depano.Commun;
using System.Runtime.InteropServices;
using Depano.Windows.Bureau;
using Depano.Windows.Capture;
using Depano.Windows.Entrees;

namespace Depano.Windows.Tests;

/// <summary>Ces tests exigent une session Windows ouverte et déverrouillée.</summary>
[Trait("Type", "Bureau")]
public class CaptureTests
{
    [Fact]
    public void Capture_l_ecran_principal()
    {
        using var c = new CaptureEcran();
        VerifierImage(c.Capturer(1000), c.Zone);
        Assert.Equal("DXGI", c.Methode);
    }

    [Fact]
    public void Capture_par_le_repli_GDI()
    {
        using var c = new CaptureGdi(Ecrans.Lister()[0]);
        VerifierImage(c.Capturer(1000), c.Zone);
    }

    [Fact]
    public void Image_complete_apres_un_changement_de_bureau()
    {
        using var c = new CaptureEcran();
        c.Capturer(1000);
        c.BureauChange();
        VerifierImage(c.Capturer(1000), c.Zone);
    }

    [Fact]
    public void Suit_le_bureau_normal() => Dans_un_fil_dedie(() =>
    {
        using var b = new BureauActif();
        Assert.True(b.Suivre());
        Assert.Equal("Default", b.Nom);
        Assert.False(b.Suivre());
    });

    [Fact]
    public void Place_le_pointeur_au_pixel_demande() => Dans_un_fil_dedie(() =>
    {
        SetThreadDpiAwarenessContext(-4); // PerMonitorV2
        GetCursorPos(out var avant);
        var sortie = new SortieWindows(() => { });
        try
        {
            sortie.Deplacer(321, 234);
            Thread.Sleep(50);
            GetCursorPos(out var p);
            Assert.InRange(p.X, 320, 322);
            Assert.InRange(p.Y, 233, 235);
        }
        finally
        {
            sortie.Deplacer(avant.X, avant.Y);
        }
    });

    private static void VerifierImage(ImageEcran? i, Zone zone)
    {
        Assert.NotNull(i);
        Assert.Equal((zone.Largeur, zone.Hauteur), (i.Largeur, i.Hauteur));
        Assert.Equal(i.Largeur * i.Hauteur * 4, i.Bgra.Length);
        Assert.Contains(i.Bgra, o => o != 0 && o != 255);
    }

    private static void Dans_un_fil_dedie(Action essai)
    {
        Exception? erreur = null;
        var fil = new Thread(() =>
        {
            try { essai(); } catch (Exception e) { erreur = e; }
        });
        fil.Start();
        fil.Join();
        if (erreur is not null) throw new Xunit.Sdk.XunitException(erreur.ToString());
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct Point { public int X, Y; }

    [DllImport("user32.dll")] private static extern bool GetCursorPos(out Point p);
    [DllImport("user32.dll")] private static extern nint SetThreadDpiAwarenessContext(nint contexte);
}
