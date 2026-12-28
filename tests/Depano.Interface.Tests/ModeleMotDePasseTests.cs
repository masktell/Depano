using Depano.Conduite;

namespace Depano.Interface.Tests;

public class ModeleMotDePasseTests
{
    private readonly List<(Uri, string?)> _enregistres = [];
    private ResultatMotDePasse _resultat = ResultatMotDePasse.Enregistre;
    private int _termines;

    private ModeleMotDePasse Creer(bool changement)
    {
        var modele = new ModeleMotDePasse(changement, "depano.test", (serveur, nouveau) =>
        {
            _enregistres.Add((serveur, nouveau));
            return _resultat;
        });
        modele.Termine += () => _termines++;
        return modele;
    }

    [Fact]
    public async Task Premiere_utilisation()
    {
        var m = Creer(changement: false);
        await m.Enregistrer("depano.test", "correct cheval", "correct cheval", verifie: true);
        Assert.Equal([(new Uri("wss://depano.test"), "correct cheval")], _enregistres);
        Assert.Equal((1, null), (_termines, m.Erreur));
    }

    [Theory]
    [InlineData("correct cheval", "correct cheval", false, "Vérifiez d'abord qui est l'aidant, puis cochez la case.")]
    [InlineData("court", "court", true, "Il faut au moins 10 caractères.")]
    [InlineData("correct cheval", "correct chevaux", true, "Les deux mots de passe sont différents.")]
    public async Task Saisie_refusee(string nouveau, string confirmation, bool verifie, string erreur)
    {
        var m = Creer(changement: false);
        await m.Enregistrer("depano.test", nouveau, confirmation, verifie);
        Assert.Equal(erreur, m.Erreur);
        Assert.Empty(_enregistres);
        Assert.Equal(0, _termines);
    }

    [Fact]
    public async Task Enregistrement_refuse()
    {
        _resultat = ResultatMotDePasse.EcritureImpossible;
        var m = Creer(changement: true);
        await m.Enregistrer("depano.test", "correct cheval", "correct cheval", verifie: true);
        Assert.Equal([(new Uri("wss://depano.test"), "correct cheval")], _enregistres);
        Assert.Equal((0, "Windows a refusé l'enregistrement. Réessayez."), (_termines, m.Erreur));
    }

    [Fact]
    public async Task Adresse_refusee()
    {
        var m = Creer(changement: false);
        await m.Enregistrer("depano", "correct cheval", "correct cheval", verifie: true);
        Assert.Equal("Il faut l'adresse complète du serveur de signalisation. Exemple : https://depano.exemple.fr", m.Erreur);
        Assert.Empty(_enregistres);
    }

    [Fact]
    public async Task Mot_de_passe_garde_s_il_reste_vide()
    {
        await Creer(changement: true).Enregistrer("autre.test", "", "", verifie: true);
        Assert.Equal([(new Uri("wss://autre.test"), null)], _enregistres);
        var premiere = Creer(changement: false);
        await premiere.Enregistrer("autre.test", "", "", verifie: true);
        Assert.Equal("Il faut au moins 10 caractères.", premiere.Erreur);
    }

    [Fact]
    public void Abandon_seulement_pour_un_changement()
    {
        Creer(changement: false).Annuler();
        Assert.Equal(0, _termines);
        Creer(changement: true).Annuler();
        Assert.Equal(1, _termines);
    }
}
