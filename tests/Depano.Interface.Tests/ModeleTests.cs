using Depano.Conduite;
using Microsoft.Extensions.Time.Testing;

namespace Depano.Interface.Tests;

public class ModeleTests
{
    private readonly FakeTimeProvider _horloge = new();
    private readonly List<DemandeInterface> _demandes = [];
    private readonly Modele _modele;

    public ModeleTests()
    {
        _modele = new Modele(_horloge);
        _modele.Demande += _demandes.Add;
    }

    private void Recevoir(Etape etape, string? code = null, int? reste = null, int? demande = null, MotifArret? motif = null) =>
        _modele.Recevoir(new EtatInterface(etape, code, reste, demande, motif));

    [Fact]
    public void Debut_et_refus()
    {
        Assert.Equal("Un instant…", _modele.Texte);
        Recevoir(Etape.Preparation);
        Assert.Equal("Un instant…", _modele.Texte);
        Assert.Null(_modele.Bouton);
        Recevoir(Etape.Demande, reste: 60, demande: 1);
        Recevoir(Etape.Accueil); // refus
        Assert.Equal("Nouveau code", _modele.Bouton);
        _modele.DemanderCode();
        Assert.Equal([new DemanderCode()], _demandes);
    }

    [Fact]
    public void Nouvelle_version_proposee_hors_seance()
    {
        Recevoir(Etape.Code, code: "482915", reste: 300);
        Assert.False(_modele.VoirMiseAJour);
        _modele.MiseAJour = new MiseAJour(new Version(0, 3, 0), new Uri("https://depano.test/Depano-C.exe"));
        Assert.True(_modele.VoirMiseAJour);
        foreach (var etape in new[] { Etape.Demande, Etape.EnCours, Etape.Reconnexion })
        {
            Recevoir(etape, demande: 1);
            Assert.False(_modele.VoirMiseAJour);
        }
        Recevoir(Etape.Fin, motif: MotifArret.ArreteeParLAidant);
        Assert.True(_modele.VoirMiseAJour);
    }

    [Fact]
    public void Serveur_refuse()
    {
        Recevoir(Etape.Fin, motif: MotifArret.ServeurRefuse);
        Assert.Equal("L'adresse du serveur de l'aidant n'est pas la bonne. Demandez-lui de la vérifier dans Réglages de l'aidant.", _modele.Texte);
        Assert.Equal("Réessayer", _modele.Bouton);
        Assert.True(_modele.PeutChangerMotDePasse);
    }

    [Fact]
    public void Ecran_du_mot_de_passe()
    {
        Recevoir(Etape.Code, "482915", 300);
        Assert.True(_modele.PeutChangerMotDePasse);
        _modele.MotDePasse = new ModeleMotDePasse(changement: true, "", (_, _) => ResultatMotDePasse.Enregistre);
        Assert.Equal([new Arreter()], _demandes); // un code affiché ne doit plus servir
        Recevoir(Etape.Fin, motif: MotifArret.ArreteeSurLePc);
        Assert.False(_modele.VoirCode || _modele.VoirDemande || _modele.VoirMessage);
        _modele.MotDePasse.Annuler();
        Assert.Null(_modele.MotDePasse);
        Assert.Equal([new Arreter(), new DemanderCode()], _demandes);
        Recevoir(Etape.EnCours);
        Assert.False(_modele.PeutChangerMotDePasse);
    }

    [Fact]
    public void Vpn_actif()
    {
        const string texte = "Un VPN est actif sur ce PC. Coupez-le si la connexion ne se fait pas.";
        _modele.Vpn = true;
        Assert.Null(_modele.Avertissement);
        Recevoir(Etape.Code, "482915", 300);
        Assert.Equal(texte, _modele.Avertissement);
        var changements = new List<string?>();
        _modele.PropertyChanged += (_, e) => changements.Add(e.PropertyName);
        _modele.Vpn = false;
        Assert.Null(_modele.Avertissement);
        Assert.Contains(nameof(Modele.Avertissement), changements);
        _modele.Vpn = true;
        Recevoir(Etape.EnCours);
        Assert.Null(_modele.Avertissement);
        Recevoir(Etape.Reconnexion);
        Assert.Equal(texte, _modele.Avertissement);
        Recevoir(Etape.Fin, motif: MotifArret.ConnexionImpossible);
        Assert.Equal(texte, _modele.Avertissement);
        Recevoir(Etape.Fin, motif: MotifArret.ArreteeParLAidant);
        Assert.Null(_modele.Avertissement);
    }

    [Fact]
    public void Code_affiche()
    {
        var changements = new List<string?>();
        _modele.PropertyChanged += (_, e) => changements.Add(e.PropertyName);
        Recevoir(Etape.Code, "482915", 300);
        Assert.True(_modele.VoirCode);
        Assert.Equal(("482 915", "4 8 2 9 1 5"), (_modele.Code, _modele.CodeEpele));
        Assert.Equal("Encore valable 5 min 00", _modele.Decompte);
        changements.Clear();
        _horloge.Advance(TimeSpan.FromSeconds(48));
        _modele.Battre();
        Assert.Equal("Encore valable 4 min 12", _modele.Decompte);
        Assert.Equal([nameof(Modele.Decompte)], changements);
        _horloge.Advance(TimeSpan.FromSeconds(207));
        Assert.Equal("Encore valable 45 s", _modele.Decompte);
        _horloge.Advance(TimeSpan.FromSeconds(100));
        Assert.Equal("Encore valable 0 s", _modele.Decompte);
    }

    [Fact]
    public void Demande_affichee()
    {
        Recevoir(Etape.Demande, reste: 60, demande: 7);
        Assert.True(_modele.VoirDemande);
        Assert.False(_modele.VoirCode || _modele.VoirMessage);
        _horloge.Advance(TimeSpan.FromSeconds(5));
        _modele.Accepter();
        _modele.Refuser();
        Assert.Equal([new Accepter(7), new Refuser(7)], _demandes);
    }

    [Fact]
    public void Accord_possible_apres_cinq_secondes()
    {
        Recevoir(Etape.Demande, reste: 60, demande: 7);
        Assert.Equal((false, "Oui, accepter (5)"), (_modele.PeutAccepter, _modele.BoutonAccepter));
        _modele.Accepter();
        Assert.Empty(_demandes);
        var changements = new List<string?>();
        _modele.PropertyChanged += (_, e) => changements.Add(e.PropertyName);
        _horloge.Advance(TimeSpan.FromSeconds(2));
        _modele.Battre();
        Assert.Equal("Oui, accepter (3)", _modele.BoutonAccepter);
        Assert.Equal([nameof(Modele.PeutAccepter), nameof(Modele.BoutonAccepter)], changements);
        // La même demande, reçue de nouveau, ne relance pas l'attente.
        Recevoir(Etape.Demande, reste: 58, demande: 7);
        _horloge.Advance(TimeSpan.FromSeconds(3));
        Assert.Equal((true, "Oui, accepter"), (_modele.PeutAccepter, _modele.BoutonAccepter));
        Recevoir(Etape.Demande, reste: 60, demande: 8);
        Assert.False(_modele.PeutAccepter);
        _modele.Refuser();
        Assert.Equal([new Refuser(8)], _demandes);
    }

    [Fact]
    public void Avancement()
    {
        Recevoir(Etape.Preparation);
        Assert.False(_modele.VoirEtapes);
        Recevoir(Etape.Code, "482915", 300);
        Assert.True(_modele.VoirEtapes);
        Recevoir(Etape.Demande, reste: 60, demande: 1);
        Assert.True(_modele.VoirEtapes);
        Recevoir(Etape.EnCours);
        Assert.False(_modele.VoirEtapes);
    }

    [Fact]
    public void Reponse_sans_demande_affichee()
    {
        _modele.Accepter();
        Recevoir(Etape.Demande, reste: 60, demande: 7);
        Recevoir(Etape.Fin, motif: MotifArret.AidantParti);
        _modele.Accepter();
        Assert.Empty(_demandes);
    }

    [Fact]
    public void Messages_de_fin()
    {
        var textes = new HashSet<string>();
        foreach (var motif in Enum.GetValues<MotifArret>())
        {
            Recevoir(Etape.Fin, motif: motif);
            Assert.True(_modele.VoirMessage);
            Assert.NotNull(_modele.Bouton);
            Assert.True(textes.Add(_modele.Texte), $"{motif} : texte déjà utilisé");
            Assert.Matches("Appuyez|appuyez|Demandez", _modele.Texte);
        }
        Recevoir(Etape.Fin, motif: MotifArret.PasDeConnexion);
        Assert.Equal("Pas de connexion Internet. Vérifiez que la box est allumée, puis appuyez sur Réessayer.", _modele.Texte);
        Assert.Equal("Réessayer", _modele.Bouton);
    }

    [Fact]
    public void Coupure()
    {
        Recevoir(Etape.EnCours);
        Assert.True(_modele.EnSeance);
        Assert.Equal("Aide en cours", _modele.Bandeau);
        Recevoir(Etape.Reconnexion);
        Assert.True(_modele.EnSeance);
        Assert.Equal("Reconnexion…", _modele.Bandeau);
        _modele.Arreter();
        Assert.Equal([new Arreter()], _demandes);
        Recevoir(Etape.Fin, motif: MotifArret.ArreteeSurLePc);
        Assert.False(_modele.EnSeance);
    }
}
