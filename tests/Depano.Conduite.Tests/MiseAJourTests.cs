using System.Net;

namespace Depano.Conduite.Tests;

public class MiseAJourTests
{
    private const string Fichier = "https://github.com/masktell/Depano/releases/download/v0.3.0/Depano-C.exe";

    private static string Publication(string numero = "v0.3.0", string? adresse = null) =>
        $$"""{"tag_name":"{{numero}}","assets":[{"name":"Depano-S.apk","browser_download_url":"https://github.com/masktell/Depano/releases/download/v0.3.0/Depano-S.apk"},{"name":"Depano-C.exe","browser_download_url":"{{adresse ?? Fichier.Replace("v0.3.0", numero)}}"}]}""";

    private static readonly Version Actuelle = new(0, 2, 0);

    [Fact]
    public void Version_plus_recente() =>
        Assert.Equal(new MiseAJour(new Version(0, 3, 0), new Uri(Fichier)), MiseAJour.Lire(Publication(), Actuelle));

    [Theory]
    [InlineData("v0.2.0")]
    [InlineData("v0.1.9")]
    [InlineData("v0.10")]
    [InlineData("nouvelle")]
    [InlineData("")]
    public void Rien_a_proposer(string numero) => Assert.Null(MiseAJour.Lire(Publication(numero), Actuelle));

    [Fact]
    public void Les_numeros_se_comparent_en_nombres() => Assert.NotNull(MiseAJour.Lire(Publication("v0.10.0"), new Version(0, 9, 0)));

    [Theory]
    [InlineData("https://exemple.fr/Depano-C.exe")]
    [InlineData("http://github.com/masktell/Depano/releases/download/v0.3.0/Depano-C.exe")]
    [InlineData("https://github.com/autre/Depano/releases/download/v0.3.0/Depano-C.exe")]
    [InlineData("https://github.com/masktell/Depano/releases/download/../../../../autre/x.exe")]
    [InlineData("fichier")]
    public void Adresse_etrangere_refusee(string adresse) => Assert.Null(MiseAJour.Lire(Publication(adresse: adresse), Actuelle));

    [Theory]
    [InlineData("")]
    [InlineData("[]")]
    [InlineData("{}")]
    [InlineData("""{"tag_name":3,"assets":[]}""")]
    [InlineData("""{"tag_name":"v0.3.0","assets":[1]}""")]
    [InlineData("""{"tag_name":"v0.3.0"}""")]
    public void Reponse_illisible(string reponse) => Assert.Null(MiseAJour.Lire(reponse, Actuelle));

    [Fact]
    public void Fichier_absent() => Assert.Null(MiseAJour.Lire(Publication(adresse: Fichier.Replace(".exe", ".zip")), Actuelle));

    private sealed class Site(HttpStatusCode etat, string texte, Exception? erreur = null) : HttpMessageHandler
    {
        public HttpRequestMessage? Recue;

        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage demande, CancellationToken arret)
        {
            Recue = demande;
            return erreur is null ? Task.FromResult(new HttpResponseMessage(etat) { Content = new StringContent(texte) }) : throw erreur;
        }
    }

    [Fact]
    public async Task Demande_la_derniere_version()
    {
        var site = new Site(HttpStatusCode.OK, Publication());
        Assert.NotNull(await MiseAJour.Chercher(Actuelle, site));
        Assert.Equal("https://api.github.com/repos/masktell/Depano/releases/latest", site.Recue!.RequestUri!.ToString());
        Assert.Equal("Depano", site.Recue.Headers.UserAgent.ToString());
    }

    [Fact]
    public async Task Sans_reponse_rien_n_est_propose()
    {
        Assert.Null(await MiseAJour.Chercher(Actuelle, new Site(HttpStatusCode.NotFound, Publication())));
        Assert.Null(await MiseAJour.Chercher(Actuelle, new Site(HttpStatusCode.OK, "", new HttpRequestException())));
        Assert.Null(await MiseAJour.Chercher(Actuelle, new Site(HttpStatusCode.OK, "", new TaskCanceledException())));
    }
}
