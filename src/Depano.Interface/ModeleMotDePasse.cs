using System.ComponentModel;
using System.Text;
using Depano.Conduite;
using Depano.Seance;

namespace Depano.Interface;

/// <summary>
/// Réglages de l'aidant : adresse de son serveur et mot de passe. <paramref name="enregistrer"/> reçoit l'adresse,
/// l'ancien mot de passe et le nouveau, null s'il ne change pas.
/// </summary>
public sealed class ModeleMotDePasse(bool changement, string serveur, Func<Uri, string?, string?, ResultatMotDePasse> enregistrer) : INotifyPropertyChanged
{
    public event PropertyChangedEventHandler? PropertyChanged;

    /// <summary>Réglages enregistrés, ou changement abandonné.</summary>
    public event Action? Termine;

    public bool Changement => changement;
    public string Titre => changement ? "Réglages de l'aidant" : "Première utilisation : réglages de l'aidant";
    public string Serveur => serveur;
    public string NomNouveau => changement ? "Nouveau mot de passe, deux fois (vide : ne pas changer)" : "Mot de passe à choisir, deux fois (10 caractères au moins)";
    public string? Erreur { get; private set; }
    public bool Libre { get; private set; } = true;

    public async Task Enregistrer(string saisieServeur, string ancien, string nouveau, string confirmation, bool verifie)
    {
        if (!Libre) return;
        var adresse = Reglages.LireAdresse(saisieServeur);
        var garder = changement && nouveau == "" && confirmation == "";
        var erreur = !verifie ? "Vérifiez d'abord qui est l'aidant, puis cochez la case."
            : adresse is null ? "Il faut l'adresse complète du serveur de signalisation. Exemple : https://depano.exemple.fr"
            : garder ? null
            : nouveau.Normalize(NormalizationForm.FormC).Length < MotDePasseAidant.LongueurMinimum
                ? $"Il faut au moins {MotDePasseAidant.LongueurMinimum} caractères."
            : nouveau != confirmation ? "Les deux mots de passe sont différents." : null;
        if (erreur is null)
        {
            Afficher(null, libre: false);
            erreur = await Task.Run(() => enregistrer(adresse!, changement ? ancien : null, garder ? null : nouveau)) switch
            {
                ResultatMotDePasse.Enregistre => null,
                ResultatMotDePasse.AncienErrone => "Le mot de passe actuel n'est pas le bon.",
                _ => "Windows a refusé l'enregistrement. Réessayez.",
            };
        }
        Afficher(erreur, libre: true);
        if (erreur is null) Termine?.Invoke();
    }

    /// <summary>Sans effet à la première utilisation : Dépano ne sert à rien sans ces réglages.</summary>
    public void Annuler()
    {
        if (changement && Libre) Termine?.Invoke();
    }

    private void Afficher(string? erreur, bool libre)
    {
        (Erreur, Libre) = (erreur, libre);
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(Erreur)));
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(Libre)));
    }
}
