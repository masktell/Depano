using System.Windows;
using System.Windows.Controls;

namespace Depano.Interface;

public partial class EcranMotDePasse : UserControl
{
    public EcranMotDePasse()
    {
        InitializeComponent();
        DataContextChanged += (_, _) => Vider();
    }

    private void Vider()
    {
        Serveur.Text = (DataContext as ModeleMotDePasse)?.Serveur ?? "";
        Ancien.Vider();
        Nouveau.Vider();
        Confirmation.Vider();
        Verifie.IsChecked = false;
    }

    private void Annuler(object sender, RoutedEventArgs e) => (DataContext as ModeleMotDePasse)?.Annuler();

    private async void Enregistrer(object sender, RoutedEventArgs e)
    {
        if (DataContext is ModeleMotDePasse modele)
            await modele.Enregistrer(Serveur.Text, Ancien.Secret, Nouveau.Secret, Confirmation.Secret, Verifie.IsChecked == true);
    }
}
