using System.ComponentModel;
using Avalonia.Controls;
using Avalonia.Interactivity;
using Avalonia.Threading;

namespace Depano.Interface;

public partial class Fenetre : Window
{
    private readonly Modele _modele;
    private const double BarreDeTitre = 60;
    private bool _confirmee;
    private double _hauteur;

    public Fenetre() : this(new Modele(TimeProvider.System)) { }

    public Fenetre(Modele modele)
    {
        InitializeComponent();
        DataContext = _modele = modele;
        modele.PropertyChanged += Suivre;
        Opened += (_, _) =>
        {
            if (Screens.ScreenFromWindow(this) is { } ecran) MaxHeight = ecran.WorkingArea.Height / ecran.Scaling - BarreDeTitre;
            SizeToContent = SizeToContent.Manual;
            LayoutUpdated += (_, _) => Ajuster();
        };
    }

    public event Action? DemandeReglages;
    public event Action<Uri>? Telecharger;

    /// <summary>La fenêtre suit la hauteur de chaque écran : SizeToContent ne la ragrandit pas sous X11.</summary>
    private void Ajuster()
    {
        var voulue = Math.Min(MaxHeight, Math.Ceiling(Annonce.DesiredSize.Height + Contenu.DesiredSize.Height));
        if (voulue == _hauteur) return;
        _hauteur = voulue;
        Height = voulue;
    }

    /// <summary>Ramène la fenêtre devant les autres.</summary>
    public void Montrer()
    {
        if (WindowState == WindowState.Minimized) WindowState = WindowState.Normal;
        Activate();
    }

    protected override async void OnClosing(WindowClosingEventArgs e)
    {
        base.OnClosing(e);
        if (_confirmee || !_modele.EnSeance || e.CloseReason == WindowCloseReason.OSShutdown) return;
        e.Cancel = true;
        if (!await new Confirmation().ShowDialog<bool>(this)) return;
        _confirmee = true;
        Close();
    }

    private void Suivre(object? sender, PropertyChangedEventArgs e)
    {
        if (e.PropertyName != nameof(Modele.VoirDemande)) return;
        // Le bureau peut refuser de donner le focus : la demande reste au moins visible.
        Topmost = _modele.VoirDemande;
        if (!_modele.VoirDemande) return;
        Montrer();
        // Entrée ou Espace, tapées par surprise, refusent.
        Dispatcher.UIThread.Post(() => BoutonRefuser.Focus(), DispatcherPriority.Input);
    }

    private void Regler(object? sender, RoutedEventArgs e) => DemandeReglages?.Invoke();

    private void DemanderTelechargement(object? sender, RoutedEventArgs e)
    {
        if (_modele.MiseAJour is { } nouvelle) Telecharger?.Invoke(nouvelle.Adresse);
    }

    private void NouveauCode(object? sender, RoutedEventArgs e) => _modele.DemanderCode();
    private void Accepter(object? sender, RoutedEventArgs e) => _modele.Accepter();
    private void Refuser(object? sender, RoutedEventArgs e) => _modele.Refuser();

    private void Agir(object? sender, RoutedEventArgs e)
    {
        if (_modele.EnSeance) _modele.Arreter();
        else _modele.DemanderCode();
    }
}
