using System.IO;
using System.Runtime.ExceptionServices;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Documents;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Shapes;
using System.Windows.Threading;
using Depano.Conduite;

namespace Depano.Interface.Tests;

public class FenetreTests
{
    private static readonly string? Captures = Environment.GetEnvironmentVariable("DEPANO_CAPTURES");

    private static void SurUnFilGraphique(Action action)
    {
        Exception? erreur = null;
        var fil = new Thread(() =>
        {
            try { action(); }
            catch (Exception e) { erreur = e; }
            Dispatcher.CurrentDispatcher.InvokeShutdown();
        });
        fil.SetApartmentState(ApartmentState.STA);
        fil.Start();
        fil.Join();
        if (erreur is not null) ExceptionDispatchInfo.Throw(erreur);
    }

    private static void Laisser() => Dispatcher.CurrentDispatcher.Invoke(() => { }, DispatcherPriority.ApplicationIdle);

    private static T Montrer<T>(T fenetre) where T : Window
    {
        (fenetre.WindowStartupLocation, fenetre.Left, fenetre.Top, fenetre.ShowActivated) = (WindowStartupLocation.Manual, -5000, -5000, false);
        fenetre.Show();
        Laisser();
        return fenetre;
    }

    private static IEnumerable<T> Trouver<T>(DependencyObject parent) where T : DependencyObject
    {
        for (var i = 0; i < VisualTreeHelper.GetChildrenCount(parent); i++)
        {
            var enfant = VisualTreeHelper.GetChild(parent, i);
            if (enfant is UIElement { IsVisible: false }) continue;
            if (enfant is T t) yield return t;
            foreach (var suivant in Trouver<T>(enfant)) yield return suivant;
        }
    }

    private static string[] Textes(Window f) => [.. Trouver<TextBlock>(f)
        .Select(t => t.Text != "" ? t.Text : string.Concat(t.Inlines.OfType<Run>().Select(r => r.Text))).Where(t => t != "")];

    /// <summary>Passages en gras et surlignés.</summary>
    private static HashSet<string> Forts(Window f) => [.. Trouver<TextBlock>(f).SelectMany(t => t.Inlines).OfType<Run>()
        .Where(r => r.FontWeight == FontWeights.Bold && r.Background is SolidColorBrush).Select(r => r.Text)];

    private static void Capturer(Window fenetre, string nom)
    {
        if (Captures is null) return;
        foreach (var echelle in new[] { 1.0, 1.5 })
        {
            var contenu = (FrameworkElement)fenetre.Content;
            var image = new RenderTargetBitmap((int)(contenu.ActualWidth * echelle), (int)(contenu.ActualHeight * echelle),
                96 * echelle, 96 * echelle, PixelFormats.Pbgra32);
            image.Render(contenu);
            var png = new PngBitmapEncoder { Frames = { BitmapFrame.Create(image) } };
            using var fichier = File.Create(System.IO.Path.Combine(Captures, $"{nom}-{echelle * 100}.png"));
            png.Save(fichier);
        }
    }

    [Fact]
    public void Ecrans() => SurUnFilGraphique(() =>
    {
        var modele = new Modele(TimeProvider.System);
        var f = Montrer(new Fenetre(modele));

        modele.Recevoir(new EtatInterface(Etape.Code, "482915", 300));
        Laisser();
        Assert.Equal(["1. Appeler", "2. Dicter", "3. Accepter", "Dictez ces chiffres à votre aidant", "482 915", modele.Decompte,
            "Pas encore au téléphone ? Appelez d'abord votre aidant.", "Nouveau code", "Réglages de l'aidant"], Textes(f));
        Assert.Equal("4 8 2 9 1 5", AutomationProperties.GetName(Trouver<TextBlock>(f).Single(t => t.Text == "482 915")));
        Capturer(f, "code");

        modele.Recevoir(new EtatInterface(Etape.Demande, Reste: 60, Demande: 1));
        Laisser();
        Assert.Equal(["1. Appeler", "2. Dicter", "3. Accepter", "Est-ce bien votre aidant au téléphone ?",
            "Vous reconnaissez sa voix ?", "Votre aidant va voir tout votre écran et pouvoir s'en servir.",
            "Un inconnu vous a appelé ?", "Banque, Microsoft, police : c'est une arnaque. Refusez et raccrochez.",
            "Non, refuser", "Oui, accepter (5)"], Textes(f));
        Assert.Equal([true, false], Trouver<Button>(f).Select(b => b.IsEnabled));
        var boutons = Trouver<Button>(f).ToArray();
        Assert.Same(boutons[0], FocusManager.GetFocusedElement(f));
        Assert.All(boutons, b => Assert.False(b.IsDefault));
        Assert.True(f.Topmost);
        Capturer(f, "demande");

        modele.Recevoir(new EtatInterface(Etape.Fin, Motif: MotifArret.PasDeConnexion));
        Laisser();
        Assert.Equal([modele.Texte, "Réessayer", "Réglages de l'aidant"], Textes(f));
        Assert.False(f.Topmost);
        Capturer(f, "fin");

        modele.Vpn = true;
        modele.Recevoir(new EtatInterface(Etape.Code, "482915", 300));
        Laisser();
        Assert.Contains(modele.Avertissement, Textes(f));
        Capturer(f, "vpn");

        modele.Vpn = false;
        modele.MiseAJour = new MiseAJour(new Version(0, 3, 0), new Uri("https://depano.test/Depano-C.exe"));
        Laisser();
        Assert.Equal("Nouvelle version 0.3.0 disponible", Textes(f).First());
        Uri? demandee = null;
        f.Telecharger += a => demandee = a;
        Trouver<Button>(f).Single(b => b.Content is "Télécharger").RaiseEvent(new RoutedEventArgs(ButtonBase.ClickEvent));
        Assert.Equal(modele.MiseAJour.Adresse, demandee);
        Capturer(f, "mise-a-jour");
        f.Close();
    });

    [Theory]
    [InlineData(false)]
    [InlineData(true)]
    public void Mot_de_passe(bool changement) => SurUnFilGraphique(() =>
    {
        var modele = new Modele(TimeProvider.System);
        var f = Montrer(new Fenetre(modele));
        modele.MotDePasse = new ModeleMotDePasse(changement, "https://depano.test", (_, _) => ResultatMotDePasse.Enregistre);
        Laisser();
        var textes = Textes(f);
        Assert.Contains("ATTENTION AUX ARNAQUES", textes);
        Assert.Contains("Ce mot de passe donne le contrôle total de cet ordinateur.", textes);
        Assert.Contains("Il ne se définit que dans deux situations :", textes);
        Assert.Contains("L'aidant est à côté de vous", textes);
        Assert.Contains("L'aidant est au téléphone", textes);
        Assert.DoesNotContain(textes, t => t.Contains("Microsoft"));
        Assert.Contains("J'ai vérifié que l'aidant est bien à côté de moi, ou que c'est bien lui au téléphone.", textes);
        Assert.Superset(new HashSet<string> { "le contrôle total", "plusieurs questions dont lui seul connaît les réponses" }, Forts(f));
        Assert.Equal("https://depano.test", Trouver<TextBox>(f).Single().Text);
        Assert.Equal(2, Trouver<PasswordBox>(f).Count());
        Assert.All(Trouver<PasswordBox>(f), c => Assert.NotEqual("", AutomationProperties.GetName(c)));
        foreach (var champ in Trouver<ChampSecret>(f).ToArray())
        {
            Trouver<PasswordBox>(champ).Single().Password = "secret";
            var oeil = Trouver<System.Windows.Controls.Primitives.ToggleButton>(champ).Single();
            Assert.Equal("Voir les caractères", AutomationProperties.GetName(oeil));
            oeil.IsChecked = true;
            Laisser();
            Assert.Empty(Trouver<PasswordBox>(champ));
            var visible = Trouver<TextBox>(champ).Single();
            Assert.Equal("secret", visible.Text);
            Assert.NotEqual("", AutomationProperties.GetName(visible));
            visible.Text = "secret 2";
            oeil.IsChecked = false;
            Laisser();
            Assert.Equal("secret 2", champ.Secret);
            Assert.Equal("secret 2", Trouver<PasswordBox>(champ).Single().Password);
            champ.Vider();
            Assert.Equal("", champ.Secret);
        }
        Assert.Equal(changement, textes.Contains("Annuler"));
        Assert.False(Trouver<CheckBox>(f).Single(c => c.Name == "Verifie").IsChecked);
        Capturer(f, changement ? "changement" : "premiere");
        Assert.True(f.MaxHeight <= SystemParameters.WorkArea.Height);
        f.MaxHeight = 400; // petit écran
        Laisser();
        Assert.True(Trouver<ScrollViewer>(f).First().ScrollableHeight > 0);
        f.Close();
    });

    [Fact]
    public void Fermeture_confirmee_pendant_une_seance() => SurUnFilGraphique(() =>
    {
        var modele = new Modele(TimeProvider.System);
        var questions = 0;
        var reponse = false;
        var f = Montrer(new Fenetre(modele) { Confirmer = () => { questions++; return reponse; } });
        var fermee = false;
        f.Closed += (_, _) => fermee = true;
        modele.Recevoir(new EtatInterface(Etape.EnCours));
        f.Close();
        Assert.Equal((1, false), (questions, fermee));
        reponse = true;
        f.Close();
        Assert.Equal((2, true), (questions, fermee));
    });

    [Theory]
    [InlineData(700, 0, 0, 0, 12, 12)]        // en haut
    [InlineData(700, 400, 12, 12, 12, 12)]    // au milieu
    [InlineData(0, 400, 0, 12, 12, 0)]        // à gauche
    [InlineData(1600, 400, 12, 0, 0, 12)]     // à droite
    [InlineData(700, 940, 12, 12, 0, 0)]      // sur la barre des tâches
    [InlineData(700, 980, 12, 12, 0, 0)]      // tout en bas
    [InlineData(1600, 0, 0, 0, 0, 12)]        // dans le coin en haut à droite
    public void Coins_du_bandeau(double x, double y, double hautGauche, double hautDroit, double basDroit, double basGauche) =>
        Assert.Equal(new CornerRadius(hautGauche, hautDroit, basDroit, basGauche),
            Bandeau.Coins(new Rect(x, y, 320, 100), new Rect(0, 0, 1920, 1080), new Rect(0, 0, 1920, 1040)));

    [Fact]
    public void Bandeau_sans_focus_ni_fermeture() => SurUnFilGraphique(() =>
    {
        var modele = new Modele(TimeProvider.System);
        var demandes = new List<DemandeInterface>();
        modele.Demande += demandes.Add;
        modele.Recevoir(new EtatInterface(Etape.EnCours));
        var b = new Bandeau(modele);
        b.Show();
        Laisser();
        var ecran = SystemParameters.WorkArea;
        Assert.Equal(ecran.Top, b.Top, 1.0);
        Assert.Equal(ecran.Left + ecran.Width / 2, b.Left + b.ActualWidth / 2, 1.0);
        Assert.False(b.IsActive);
        Assert.True(b.Topmost);
        const int sansActivation = 0x08000000;
        Assert.NotEqual(0, Bandeau.StyleEtendu(new WindowInteropHelper(b).Handle) & sansActivation);
        Assert.Contains("Aide en cours", Textes(b));
        Assert.True(Trouver<Ellipse>(b).Single().HasAnimatedProperties);
        Capturer(b, "bandeau");
        var cadre = (Border)b.Content;
        Assert.Equal(new CornerRadius(0, 0, 12, 12), cadre.CornerRadius);
        (b.Left, b.Top) = (ecran.Left + 200, ecran.Top + 200);
        Laisser();
        Assert.Equal(new CornerRadius(12), cadre.CornerRadius);
        Capturer(b, "bandeau-libre");

        b.Close();
        Assert.True(b.IsVisible);
        modele.Recevoir(new EtatInterface(Etape.Reconnexion));
        Laisser();
        Assert.Contains("Reconnexion…", Textes(b));
        modele.Vpn = true;
        Laisser();
        Assert.Contains(modele.Avertissement, Textes(b));
        Capturer(b, "reconnexion");
        Trouver<Button>(b).Single().RaiseEvent(new RoutedEventArgs(System.Windows.Controls.Primitives.ButtonBase.ClickEvent));
        Assert.Equal([new Arreter()], demandes);
        b.Retirer();
        Assert.False(b.IsVisible);
    });
}
