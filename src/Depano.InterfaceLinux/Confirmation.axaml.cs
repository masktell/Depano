using Avalonia.Controls;
using Avalonia.Interactivity;

namespace Depano.Interface;

/// <summary>Demande au parent s'il veut vraiment fermer pendant une séance.</summary>
public partial class Confirmation : Window
{
    public Confirmation()
    {
        InitializeComponent();
        Opened += (_, _) => BoutonNon.Focus();
    }

    private void Oui(object? sender, RoutedEventArgs e) => Close(true);
    private void Non(object? sender, RoutedEventArgs e) => Close(false);
}
