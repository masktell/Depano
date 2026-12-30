using Avalonia.Automation;
using Avalonia.Controls;
using Avalonia.Interactivity;

namespace Depano.Interface;

/// <summary>Champ de mot de passe, avec un œil pour voir ou cacher les caractères.</summary>
public partial class ChampSecret : UserControl
{
    public ChampSecret() => InitializeComponent();

    /// <summary>Lu par les lecteurs d'écran.</summary>
    public string? Nom
    {
        get => AutomationProperties.GetName(Champ);
        set => AutomationProperties.SetName(Champ, value);
    }

    public string Secret => Champ.Text ?? "";

    /// <summary>Efface la saisie et la cache de nouveau.</summary>
    public void Vider()
    {
        Champ.Clear();
        Oeil.IsChecked = false;
    }

    private void Changer(object? sender, RoutedEventArgs e) => Champ.RevealPassword = Oeil.IsChecked == true;
}
