using System.ComponentModel;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Interop;
using System.Windows.Threading;

namespace Depano.Interface;

public partial class Fenetre : Window
{
    private readonly Modele _modele;

    public Fenetre(Modele modele)
    {
        InitializeComponent();
        DataContext = _modele = modele;
        modele.PropertyChanged += Suivre;
    }

    protected override void OnSourceInitialized(EventArgs e)
    {
        base.OnSourceInitialized(e);
        // Barre de titre sombre. Sans effet sur un Windows trop ancien.
        var sombre = 1;
        _ = DwmSetWindowAttribute(new WindowInteropHelper(this).Handle, 20, ref sombre, sizeof(int));
    }

    public event Action? DemandeReglages;
    public event Action<Uri>? Telecharger;

    /// <summary>Demande au parent s'il veut vraiment fermer pendant une séance.</summary>
    public Func<bool> Confirmer { get; init; } = () => MessageBox.Show(
        "Votre aidant est en train de vous aider. Voulez-vous arrêter l'aide et fermer Dépano C ?", "Dépano C",
        MessageBoxButton.YesNo, MessageBoxImage.Question, MessageBoxResult.No) == MessageBoxResult.Yes;

    /// <summary>Ramène la fenêtre devant les autres.</summary>
    public void Montrer()
    {
        if (WindowState == WindowState.Minimized) WindowState = WindowState.Normal;
        Activate();
    }

    /// <summary>Comme <see cref="Montrer"/>, même pendant que l'aidant agit dans un autre programme.</summary>
    public void PasserDevant()
    {
        // Windows n'accorde le premier plan qu'au programme à l'origine de la dernière frappe. F24 n'a pas d'effet.
        keybd_event(F24, 0, 0, 0);
        keybd_event(F24, 0, Relachee, 0);
        Montrer();
    }

    private const byte F24 = 0x87;
    private const uint Relachee = 2;

    [DllImport("user32.dll"), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
    private static extern void keybd_event(byte touche, byte position, uint options, nuint extra);

    /// <summary>Autorise une autre fenêtre à passer au premier plan.</summary>
    public static void CederPremierPlan() => AllowSetForegroundWindow(-1);

    protected override void OnClosing(CancelEventArgs e)
    {
        if (_modele.EnSeance && !Confirmer()) e.Cancel = true;
        base.OnClosing(e);
    }

    private void Suivre(object? sender, PropertyChangedEventArgs e)
    {
        if (e.PropertyName != nameof(Modele.VoirDemande)) return;
        // Windows peut refuser de donner le focus : la demande reste au moins visible.
        Topmost = _modele.VoirDemande;
        if (!_modele.VoirDemande) return;
        Montrer();
        // Le bouton n'accepte le focus qu'une fois affiché. Entrée ou Espace, tapées par surprise, refusent.
        Dispatcher.BeginInvoke(() => BoutonRefuser.Focus(), DispatcherPriority.Input);
    }

    private void Regler(object sender, RoutedEventArgs e) => DemandeReglages?.Invoke();
    private void DemanderTelechargement(object sender, RoutedEventArgs e)
    {
        if (_modele.MiseAJour is { } nouvelle) Telecharger?.Invoke(nouvelle.Adresse);
    }

    private void NouveauCode(object sender, RoutedEventArgs e) => _modele.DemanderCode();
    private void Accepter(object sender, RoutedEventArgs e) => _modele.Accepter();
    private void Refuser(object sender, RoutedEventArgs e) => _modele.Refuser();

    private void Agir(object sender, RoutedEventArgs e)
    {
        if (_modele.EnSeance) _modele.Arreter();
        else _modele.DemanderCode();
    }

    [DllImport("dwmapi.dll"), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
    private static extern int DwmSetWindowAttribute(nint fenetre, int attribut, ref int valeur, int taille);

    [DllImport("user32.dll"), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool AllowSetForegroundWindow(int processus);
}
