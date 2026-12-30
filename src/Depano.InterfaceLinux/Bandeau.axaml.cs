using Avalonia;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Interactivity;
using Avalonia.Threading;

namespace Depano.Interface;

/// <summary>
/// Toujours visible pendant une séance, sauf si la question du bureau doit passer devant. Ne prend jamais le focus : l'aidant tape dans un autre programme.
/// </summary>
public partial class Bandeau : Window
{
    private readonly Modele _modele;
    private readonly DispatcherTimer _clignotement;
    private bool _retire;
    private bool _deplace;

    public Bandeau() : this(new Modele(TimeProvider.System)) { }

    public Bandeau(Modele modele)
    {
        InitializeComponent();
        DataContext = _modele = modele;
        // Deux états sans fondu : chaque image intermédiaire serait envoyée au téléphone.
        _clignotement = new DispatcherTimer(TimeSpan.FromMilliseconds(600), DispatcherPriority.Normal,
            (_, _) => Temoin.Opacity = Temoin.Opacity < 1 ? 1 : 0.15);
        _clignotement.Start();
        Opened += (_, _) => Centrer(Bounds.Width);
        SizeChanged += (_, e) => Centrer(e.NewSize.Width);
        Screens.Changed += (_, _) =>
        {
            _deplace = false;
            Centrer(Bounds.Width);
        };
    }

    /// <summary>Seule façon de fermer le bandeau.</summary>
    public void Retirer()
    {
        _retire = true;
        _clignotement.Stop();
        Close();
    }

    protected override void OnClosing(WindowClosingEventArgs e)
    {
        e.Cancel = !_retire && e.CloseReason != WindowCloseReason.OSShutdown;
        base.OnClosing(e);
    }

    private void Centrer(double largeurVoulue)
    {
        if (_deplace || (Screens.Primary ?? Screens.All.FirstOrDefault()) is not { } ecran) return;
        var largeur = (int)(largeurVoulue * ecran.Scaling);
        Position = new PixelPoint(ecran.WorkingArea.X + (ecran.WorkingArea.Width - largeur) / 2, ecran.WorkingArea.Y);
    }

    private void Deplacer(object? sender, PointerPressedEventArgs e)
    {
        if (!e.GetCurrentPoint(this).Properties.IsLeftButtonPressed) return;
        _deplace = true;
        BeginMoveDrag(e);
    }

    private void Arreter(object? sender, RoutedEventArgs e) => _modele.Arreter();
}
