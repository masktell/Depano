using Depano.Commun;
using Depano.Windows.Entrees;

namespace Depano.Windows.Tests.Entrees;

public class ActionDistanteTests
{
    [Theory]
    [InlineData("""{"t":"deplacer","x":10,"y":20}""", typeof(Deplacer))]
    [InlineData("""{"t":"bouton","b":"droit","bas":true}""", typeof(Bouton))]
    [InlineData("""{"t":"molette","d":-120}""", typeof(Molette))]
    [InlineData("""{"t":"touche","c":27,"bas":true}""", typeof(Touche))]
    [InlineData("""{"t":"texte","v":"é"}""", typeof(Texte))]
    [InlineData("""{"t":"elever"}""", typeof(Elever))]
    public void Message_valide(string json, Type attendu)
    {
        Assert.True(ActionDistante.Lire(json, out var a));
        Assert.IsType(attendu, a);
    }

    [Fact]
    public void Valeurs_conservees()
    {
        ActionDistante.Lire("""{"t":"deplacer","x":10,"y":-20}""", out var d);
        ActionDistante.Lire("""{"t":"bouton","b":"droit","bas":true}""", out var b);
        Assert.Equal(new Deplacer(10, -20), d);
        Assert.Equal(new Bouton(BoutonSouris.Droit, true), b);
    }

    [Theory]
    [InlineData("""{"t":"sas"}""")]
    [InlineData("")]
    [InlineData("pas du json")]
    [InlineData("[]")]
    [InlineData("""{"t":"inconnu"}""")]
    [InlineData("""{"t":5}""")]
    [InlineData("""{"t":"deplacer","x":"a"}""")]
    [InlineData("""{"t":"touche","c":99999,"bas":true}""")]
    [InlineData("""{"t":"touche","c":0,"bas":true}""")]
    [InlineData("""{"t":"bouton","b":"7","bas":true}""")]
    [InlineData("""{"t":"texte","v":"\uD83D"}""")]
    public void Message_invalide_refuse(string json) =>
        Assert.False(ActionDistante.Lire(json, out _));

    [Theory]
    [InlineData(1000, true)]
    [InlineData(1001, false)]
    public void Texte_limite_a_1000_caracteres(int longueur, bool accepte) =>
        Assert.Equal(accepte, ActionDistante.Lire(
            $$"""{"t":"texte","v":"{{new string('a', longueur)}}"}""", out _));

    [Fact]
    public void Messages_choisir_et_redemarrer()
    {
        Assert.True(ActionDistante.Lire("""{"t":"choisir","n":2}""", out var choix));
        Assert.Equal(new Choisir(2), choix);
        Assert.True(ActionDistante.Lire("""{"t":"redemarrer"}""", out var redemarrage));
        Assert.Equal(new Redemarrer(), redemarrage);
        Assert.False(ActionDistante.Lire("""{"t":"choisir"}""", out _));
    }
}
