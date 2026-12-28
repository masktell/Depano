using System.ComponentModel;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Input;
using System.Windows.Interop;
using Microsoft.Win32;

namespace Depano.Interface;

/// <summary>Toujours visible pendant une séance. Ne prend jamais le focus : l'aidant tape dans un autre programme.</summary>
public partial class Bandeau : Window
{
    private const int IndexStyleEtendu = -20;
    private const int SansActivation = 0x08000000;
    private const int HorsDesFenetres = 0x00000080;
    private readonly Modele _modele;
    private bool _retire;

    public Bandeau(Modele modele)
    {
        InitializeComponent();
        DataContext = _modele = modele;
        ContentRendered += (_, _) => Centrer();
        LocationChanged += (_, _) => Arrondir();
        SizeChanged += (_, _) => Arrondir();
        SystemEvents.DisplaySettingsChanged += EcransChanges;
    }

    /// <summary>Seule façon de fermer le bandeau.</summary>
    public void Retirer()
    {
        _retire = true;
        Close();
    }

    /// <summary>Arrondi, sauf aux coins qui touchent un bord de l'écran ou la barre des tâches.</summary>
    internal static CornerRadius Coins(Rect bandeau, Rect ecran, Rect travail)
    {
        const double tolerance = 3, rayon = 12;
        bool Touche(double a, double b, double c) => a <= Math.Max(b, c) + tolerance;
        var gauche = Touche(bandeau.Left, ecran.Left, travail.Left);
        var haut = Touche(bandeau.Top, ecran.Top, travail.Top);
        var droite = Touche(-bandeau.Right, -ecran.Right, -travail.Right);
        var bas = Touche(-bandeau.Bottom, -ecran.Bottom, -travail.Bottom);
        double Coin(bool a, bool b) => a || b ? 0 : rayon;
        return new CornerRadius(Coin(haut, gauche), Coin(haut, droite), Coin(bas, droite), Coin(bas, gauche));
    }

    private void Arrondir()
    {
        var fenetre = new WindowInteropHelper(this).Handle;
        var infos = new InfosEcran { Taille = Marshal.SizeOf<InfosEcran>() };
        if (fenetre == 0 || !GetWindowRect(fenetre, out var place) || !GetMonitorInfo(MonitorFromWindow(fenetre, LePlusProche), ref infos)) return;
        Cadre.CornerRadius = Coins(place.EnRect(), infos.Ecran.EnRect(), infos.Travail.EnRect());
    }

    internal static int StyleEtendu(nint fenetre) => GetWindowLong(fenetre, IndexStyleEtendu);

    protected override void OnSourceInitialized(EventArgs e)
    {
        base.OnSourceInitialized(e);
        var fenetre = new WindowInteropHelper(this).Handle;
        _ = SetWindowLong(fenetre, IndexStyleEtendu, StyleEtendu(fenetre) | SansActivation | HorsDesFenetres);
        Centrer();
    }

    protected override void OnClosing(CancelEventArgs e)
    {
        e.Cancel = !_retire;
        base.OnClosing(e);
    }

    protected override void OnClosed(EventArgs e)
    {
        SystemEvents.DisplaySettingsChanged -= EcransChanges;
        base.OnClosed(e);
    }

    private void EcransChanges(object? sender, EventArgs e) => Dispatcher.BeginInvoke(Centrer);

    private void Centrer()
    {
        var ecran = SystemParameters.WorkArea;
        Left = ecran.Left + (ecran.Width - ActualWidth) / 2;
        Top = ecran.Top;
    }

    private void Deplacer(object sender, MouseButtonEventArgs e)
    {
        DragMove();
        // Toujours entièrement visible, pour garder « ARRÊTER » à portée.
        Left = Math.Clamp(Left, SystemParameters.VirtualScreenLeft,
            SystemParameters.VirtualScreenLeft + SystemParameters.VirtualScreenWidth - ActualWidth);
        Top = Math.Clamp(Top, SystemParameters.VirtualScreenTop,
            SystemParameters.VirtualScreenTop + SystemParameters.VirtualScreenHeight - ActualHeight);
    }

    private void Arreter(object sender, RoutedEventArgs e) => _modele.Arreter();

    private const uint LePlusProche = 2;

    [StructLayout(LayoutKind.Sequential)]
    private struct Bords
    {
        public int Gauche, Haut, Droite, Bas;
        public readonly Rect EnRect() => new(Gauche, Haut, Math.Max(0, Droite - Gauche), Math.Max(0, Bas - Haut));
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct InfosEcran
    {
        public int Taille;
        public Bords Ecran, Travail;
        public uint Options;
    }

    [DllImport("user32.dll"), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool GetWindowRect(nint fenetre, out Bords place);

    [DllImport("user32.dll"), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
    private static extern nint MonitorFromWindow(nint fenetre, uint sinon);

    [DllImport("user32.dll", EntryPoint = "GetMonitorInfoW"), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool GetMonitorInfo(nint ecran, ref InfosEcran infos);

    [DllImport("user32.dll", EntryPoint = "GetWindowLongW"), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
    private static extern int GetWindowLong(nint fenetre, int index);

    [DllImport("user32.dll", EntryPoint = "SetWindowLongW"), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
    private static extern int SetWindowLong(nint fenetre, int index, int valeur);
}
