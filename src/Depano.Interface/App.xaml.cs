using System.Diagnostics;
using System.Windows;
using System.Windows.Interop;
using System.Windows.Threading;
using Depano.Conduite;
using Depano.Windows.Reseau;
using Microsoft.Win32;

namespace Depano.Interface;

public partial class App : Application
{
    private static readonly TimeSpan FermetureMaximum = TimeSpan.FromSeconds(10);
    private InstanceUnique? _instance;
    private Assistance? _assistance;
    private Bandeau? _bandeau;
    private bool _chercheVpn;

    protected override void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e);
        Fenetre? fenetre = null;
        // Seul le programme que le parent vient de lancer peut céder le premier plan.
        Fenetre.CederPremierPlan();
        try
        {
            _instance = InstanceUnique.Ouvrir("DepanoFenetre", () => Dispatcher.BeginInvoke(() => fenetre?.Montrer()));
        }
        catch (UnauthorizedAccessException)
        {
            MessageBox.Show("Dépano C est déjà ouvert.", "Dépano C", MessageBoxButton.OK, MessageBoxImage.Information);
        }
        if (_instance is null)
        {
            Shutdown();
            return;
        }

        var modele = new Modele(TimeProvider.System);
        var coffre = new Coffre(Coffre.Normal);
        var assistance = _assistance = new Assistance(coffre.Lire, devant => Dispatcher.Invoke(() => Preparer(modele, fenetre!, devant)));
        MainWindow = fenetre = new Fenetre(modele);
        modele.Demande += assistance.Recevoir;
        modele.PropertyChanged += (_, p) =>
        {
            if (p.PropertyName == nameof(Modele.EnSeance)) SuivreSeance(modele, fenetre);
        };
        assistance.Change += etat => Dispatcher.BeginInvoke(() => modele.Recevoir(etat));
        new DispatcherTimer(TimeSpan.FromSeconds(1), DispatcherPriority.Normal, (_, _) => Battre(modele), Dispatcher).Start();
        SystemEvents.SessionSwitch += SessionChangee;
        void Regler()
        {
            var actuels = coffre.Lire();
            modele.MotDePasse = new ModeleMotDePasse(actuels is not null, actuels is null ? "" : Reglages.EcrireAdresse(actuels.Serveur), coffre.Definir);
        }
        fenetre.DemandeReglages += Regler;
        fenetre.Telecharger += adresse => Process.Start(new ProcessStartInfo(adresse.AbsoluteUri) { UseShellExecute = true })?.Dispose();
        fenetre.Show();
        ChercherMiseAJour(modele);
        if (coffre.Lire() is null) Regler();
        else modele.DemanderCode();
    }

    protected override void OnExit(ExitEventArgs e)
    {
        SystemEvents.SessionSwitch -= SessionChangee;
        // Rien ne doit rester actif une fois la fenêtre fermée.
        _assistance?.Fermer().Wait(FermetureMaximum);
        _instance?.Dispose();
        base.OnExit(e);
    }

    private static nint Preparer(Modele modele, Fenetre fenetre, bool devant)
    {
        if (devant) fenetre.PasserDevant();
        else if (modele.EnSeance) fenetre.WindowState = WindowState.Minimized;
        return new WindowInteropHelper(fenetre).Handle;
    }

    private void SessionChangee(object sender, SessionSwitchEventArgs e)
    {
        if (e.Reason is SessionSwitchReason.ConsoleDisconnect or SessionSwitchReason.SessionLogoff) _assistance?.SessionChangee();
    }

    private static async void ChercherMiseAJour(Modele modele) =>
        modele.MiseAJour = await MiseAJour.Chercher(typeof(App).Assembly.GetName().Version!);

    private async void Battre(Modele modele)
    {
        modele.Battre();
        if (_chercheVpn) return;
        _chercheVpn = true;
        modele.Vpn = await Task.Run(RouteDirecte.VpnActif);
        _chercheVpn = false;
    }

    private void SuivreSeance(Modele modele, Fenetre fenetre)
    {
        if (modele.EnSeance == _bandeau is not null) return;
        if (modele.EnSeance)
        {
            _bandeau = new Bandeau(modele);
            _bandeau.Show();
            fenetre.WindowState = WindowState.Minimized;
        }
        else
        {
            _bandeau!.Retirer();
            _bandeau = null;
            fenetre.Montrer();
        }
    }
}
