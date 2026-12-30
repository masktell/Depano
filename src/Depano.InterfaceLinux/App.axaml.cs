using System.Diagnostics;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.ApplicationLifetimes;
using Avalonia.Markup.Xaml;
using Avalonia.Threading;
using Depano.Conduite;

namespace Depano.Interface;

public sealed class App : Application
{
    private static readonly TimeSpan FermetureMaximum = TimeSpan.FromSeconds(10);
    private InstanceUnique? _instance;
    private Assistance? _assistance;
    private Bandeau? _bandeau;

    public override void Initialize() => AvaloniaXamlLoader.Load(this);

    public override void OnFrameworkInitializationCompleted()
    {
        base.OnFrameworkInitializationCompleted();
        if (ApplicationLifetime is not IClassicDesktopStyleApplicationLifetime bureau) return;
        Fenetre? fenetre = null;
        _instance = InstanceUnique.Ouvrir(() => Dispatcher.UIThread.Post(() => fenetre?.Montrer()));
        if (_instance is null)
        {
            Dispatcher.UIThread.Post(() => bureau.Shutdown());
            return;
        }

        var modele = new Modele(TimeProvider.System);
        var coffre = new Coffre(Coffre.Normal);
        var assistance = _assistance = new Assistance(coffre.Lire, attente => Dispatcher.UIThread.Post(() => modele.AttenteBureau = attente));
        bureau.MainWindow = fenetre = new Fenetre(modele);
        bureau.ShutdownMode = ShutdownMode.OnMainWindowClose;
        bureau.Exit += (_, _) => Quitter();
        modele.Demande += assistance.Recevoir;
        modele.PropertyChanged += (_, p) =>
        {
            if (p.PropertyName == nameof(Modele.EnSeance)) SuivreSeance(modele, fenetre);
        };
        assistance.Change += etat => Dispatcher.UIThread.Post(() => modele.Recevoir(etat));
        new DispatcherTimer(TimeSpan.FromSeconds(1), DispatcherPriority.Normal, (_, _) => modele.Battre()).Start();
        void Regler()
        {
            var actuels = coffre.Lire();
            modele.MotDePasse = new ModeleMotDePasse(actuels is not null, actuels is null ? "" : Reglages.EcrireAdresse(actuels.Serveur), coffre.Definir);
        }
        fenetre.DemandeReglages += Regler;
        fenetre.Telecharger += adresse => Process.Start(new ProcessStartInfo("xdg-open", [adresse.AbsoluteUri]))?.Dispose();
        ChercherMiseAJour(modele);
        if (coffre.Lire() is null) Regler();
        else modele.DemanderCode();
    }

    /// <summary>Rien ne doit rester actif une fois la fenêtre fermée.</summary>
    private void Quitter()
    {
        _assistance?.Fermer().Wait(FermetureMaximum);
        _instance?.Dispose();
    }

    private static async void ChercherMiseAJour(Modele modele) =>
        modele.MiseAJour = await MiseAJour.Chercher(typeof(App).Assembly.GetName().Version!);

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
