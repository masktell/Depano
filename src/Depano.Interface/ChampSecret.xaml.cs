using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;

namespace Depano.Interface;

/// <summary>Champ de mot de passe, avec un œil pour voir ou cacher les caractères.</summary>
public partial class ChampSecret : UserControl
{
    public ChampSecret() => InitializeComponent();

    /// <summary>Lu par les lecteurs d'écran.</summary>
    public string Nom
    {
        get => AutomationProperties.GetName(Cache);
        set
        {
            AutomationProperties.SetName(Cache, value);
            AutomationProperties.SetName(Clair, value);
        }
    }

    public string Secret => Oeil.IsChecked == true ? Clair.Text : Cache.Password;

    /// <summary>Efface la saisie et la cache de nouveau.</summary>
    public void Vider()
    {
        Clair.Clear();
        Cache.Clear();
        Oeil.IsChecked = false;
    }

    private void Montrer(object sender, RoutedEventArgs e)
    {
        Clair.Text = Cache.Password;
        Clair.CaretIndex = Clair.Text.Length;
        Echanger(Cache, Clair);
    }

    private void Cacher(object sender, RoutedEventArgs e)
    {
        Cache.Password = Clair.Text;
        // Rien ne reste en clair, ni dans le champ ni dans son historique.
        Clair.IsUndoEnabled = false;
        Clair.Clear();
        Clair.IsUndoEnabled = true;
        Echanger(Clair, Cache);
    }

    private static void Echanger(Control avant, Control apres) =>
        (avant.Visibility, apres.Visibility) = (Visibility.Collapsed, Visibility.Visible);
}
