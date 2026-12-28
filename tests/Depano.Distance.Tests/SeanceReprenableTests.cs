using Depano.Seance;
using Depano.Windows.Tests.Video;

namespace Depano.Distance.Tests;

public abstract class EssaiReprise : EssaiSeance
{
    private const string BoutonBas = """{"t":"bouton","b":"gauche","bas":true}""";

    protected async Task DemarrerEtEnfoncer()
    {
        Demarrer();
        await Telephone.Agir(BoutonBas);
        await Attente.Que(() => !Sortie.Appels.IsEmpty);
    }

    protected async Task AttendreImageDecodable(int secondes)
    {
        await Attente.Que(() => !Telephone.Images.IsEmpty, secondes);
        using var decodeur = new DecodeurDeTest();
        Assert.NotNull(decodeur.Decoder(Telephone.Images.First()));
    }
}

public class CoupureTests : EssaiReprise
{
    [Fact]
    public async Task Connexion_retablie()
    {
        await DemarrerEtEnfoncer();
        Telephone.Disparaitre();
        await Attente.Que(() => !Coupures.IsEmpty, 22);
        Assert.Equal(["bouton Gauche bas", "bouton Gauche haut"], Sortie.Appels);
        Telephone.Images.Clear();
        await AttendreImageDecodable(10);
        Assert.Equal([1, 2], Telephone.Offres);
        Assert.Equal([true, false], Coupures);
        Assert.Equal(1, Serveur.DemandesDeRelais);
        await Telephone.Agir("""{"t":"molette","d":120}""");
        await Attente.Que(() => Sortie.Appels.Contains("molette 120"));
    }
}

public class ReprendreTests : EssaiReprise
{
    // Moins que les 7 secondes laissées à une connexion pour se rétablir seule.
    private const int Aussitot = 5;

    [Fact]
    public async Task Reprendre_demande_par_le_telephone()
    {
        await DemarrerEtEnfoncer();
        await Telephone.Envoyer(new Reprendre(1));
        await Attente.Que(() => Telephone.Offres.Count == 2, Aussitot);
        await Telephone.Envoyer(new Reprendre(1)); // déjà pris en compte
        Telephone.Images.Clear();
        await AttendreImageDecodable(10);
        await Task.Delay(500);
        Assert.Equal([1, 2], Telephone.Offres);
        Assert.Equal(["bouton Gauche bas", "bouton Gauche haut"], Sortie.Appels);
    }

    [Fact]
    public async Task Messages_d_une_ancienne_connexion()
    {
        await DemarrerEtEnfoncer();
        await Telephone.Envoyer(new Reprendre(1));
        await Telephone.Envoyer(new Reponse("illisible", 1));
        await Telephone.Envoyer(new Candidat("illisible", "0", 0, 1));
        await Attente.Que(() => Telephone.Offres.Count == 2, Aussitot);
        await Telephone.Envoyer(new Reponse("illisible", 1));
        await Attente.Que(() => Coupures.Contains(false), 10);
        Assert.Equal([1, 2], Telephone.Offres);
    }

    [Fact]
    public async Task Coupure_du_serveur_pendant_la_reprise()
    {
        await DemarrerEtEnfoncer();
        Telephone.Sourd = true;
        await Telephone.Envoyer(new Reprendre(1));
        await Attente.Que(() => Telephone.Offres.Count == 2, Aussitot);
        Telephone.Sourd = false;
        Serveur.Annoncer("""{"t":"depart"}""");
        Serveur.Annoncer("""{"t":"retour","n":1}""");
        await Attente.Que(() => Coupures.Contains(false), 10);
        Assert.Equal([1, 2, 3], Telephone.Offres);
    }

    [Fact]
    public async Task Serveur_retabli_sans_coupure_de_l_image()
    {
        await DemarrerEtEnfoncer();
        Serveur.Annoncer("""{"t":"retour","n":1}""");
        await Task.Delay(1000);
        Assert.Equal([1], Telephone.Offres);
        Assert.Equal(["bouton Gauche bas"], Sortie.Appels);
    }
}

public class AbandonTests : EssaiReprise
{
    private async Task CouperSansRetour()
    {
        await DemarrerEtEnfoncer();
        Telephone.Sourd = true;
        await Telephone.Envoyer(new Reprendre(1));
        await Attente.Que(() => Telephone.Offres.Count == 2, 3);
    }

    [Fact]
    public async Task Abandon_apres_60_secondes()
    {
        await CouperSansRetour();
        Horloge.Advance(TimeSpan.FromSeconds(59));
        await Task.Delay(300);
        Assert.False(Seance.IsCompleted);
        Horloge.Advance(TimeSpan.FromSeconds(1));
        Assert.Equal(FinSeance.ConnexionPerdue, await Seance.WaitAsync(TimeSpan.FromSeconds(5)));
        await Attente.Que(() => Telephone.FinRecue, 2);
    }

    [Fact]
    public async Task Compte_remis_a_zero_apres_une_reprise()
    {
        await DemarrerEtEnfoncer();
        await Telephone.Envoyer(new Reprendre(1));
        await Attente.Que(() => Coupures.Contains(false), 10);
        Horloge.Advance(TimeSpan.FromSeconds(50));
        await Telephone.Envoyer(new Reprendre(2));
        await Attente.Que(() => Coupures.Count(c => c) == 2, 5);
        Horloge.Advance(TimeSpan.FromSeconds(50));
        await Attente.Que(() => Coupures.Count(c => !c) == 2, 10);
        Assert.False(Seance.IsCompleted);
    }

    [Fact]
    public async Task Fin_recue_pendant_la_coupure()
    {
        await CouperSansRetour();
        await Telephone.Terminer();
        Assert.Equal(FinSeance.ArreteeParLeTelephone, await Seance.WaitAsync(TimeSpan.FromSeconds(3)));
        Assert.Equal(2, Telephone.Offres.Count);
    }

    [Fact]
    public async Task Arret_du_pc_pendant_la_coupure()
    {
        await CouperSansRetour();
        await Arret.CancelAsync();
        Assert.Equal(FinSeance.ArreteeSurLePc, await Seance.WaitAsync(TimeSpan.FromSeconds(3)));
        await Attente.Que(() => Telephone.FinRecue, 2);
    }

    [Fact]
    public async Task Arret_sans_serveur_ni_image()
    {
        await DemarrerEtEnfoncer();
        await Serveur.DisposeAsync(); // plus aucun retour possible
        Assert.False(Seance.IsCompleted);
        Telephone.Disparaitre();
        Assert.Equal(FinSeance.ConnexionPerdue, await Seance.WaitAsync(TimeSpan.FromSeconds(22)));
    }
}

public class CessionTests : EssaiReprise
{
    [Fact]
    public async Task Ceder_sans_fin()
    {
        TotalEcrans = 2;
        await DemarrerEtEnfoncer();
        await Attente.Que(() => Telephone.Messages.Any(m => m.Contains("ecran")));
        await Telephone.Agir("""{"t":"choisir","n":2}""");
        await Attente.Que(() => Telephone.Messages.Any(m => m.Contains("\"n\":2")));
        await Telephone.Agir("""{"t":"bouton","b":"droit","bas":true}""");
        await Attente.Que(() => Sortie.Appels.Contains("bouton Droit bas"));

        Assert.Equal(new Depart(2, 2, Reprise: true), await Reprenable.Ceder().WaitAsync(TimeSpan.FromSeconds(5)));
        Assert.Equal(FinSeance.Cedee, await Seance.WaitAsync(TimeSpan.FromSeconds(5)));
        Assert.Equal("bouton Droit haut", Sortie.Appels.Last());
        await Task.Delay(300);
        Assert.False(Telephone.FinRecue);
    }

    [Fact]
    public async Task Ceder_apres_la_fin()
    {
        await DemarrerEtEnfoncer();
        await Telephone.Terminer();
        await Seance.WaitAsync(TimeSpan.FromSeconds(5));
        Assert.Null(await Reprenable.Ceder());
    }

    [Fact]
    public async Task Fin_du_telephone_pendant_la_cession()
    {
        await DemarrerEtEnfoncer();
        await Telephone.Terminer();
        var depart = await Reprenable.Ceder().WaitAsync(TimeSpan.FromSeconds(5));
        Assert.Equal(depart is null ? FinSeance.ArreteeParLeTelephone : FinSeance.Cedee, await Seance);
    }

    [Fact]
    public async Task Depart_en_reprise()
    {
        Depart = new Depart(4, 1, Reprise: true);
        Demarrer();
        await AttendreImageDecodable(10);
        Assert.Equal([4], Telephone.Offres);
        Assert.Equal([false], Coupures);
        Assert.Equal(1, Serveur.DemandesDeRelais);
    }

    [Fact]
    public async Task Depart_en_reprise_sans_reponse()
    {
        Depart = new Depart(4, 1, Reprise: true);
        Demarrer();
        Telephone.Sourd = true;
        await Attente.Que(() => Telephone.Offres.Count == 1);
        Horloge.Advance(TimeSpan.FromSeconds(60));
        Assert.Equal(FinSeance.ConnexionPerdue, await Seance.WaitAsync(TimeSpan.FromSeconds(5)));
    }
}
