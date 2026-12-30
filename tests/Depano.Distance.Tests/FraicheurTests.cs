using Depano.Commun;
using Depano.Windows.Entrees;

namespace Depano.Distance.Tests;

public class FraicheurTests
{
    private static readonly ActionDistante Appui = new Bouton(BoutonSouris.Gauche, true);
    private readonly Fraicheur _fraicheur = new();

    /// <summary>L'horloge du téléphone n'est pas celle du PC : seuls les écarts comptent.</summary>
    private bool Accepter(ActionDistante action, double envoi, double reception) =>
        _fraicheur.Accepter(action with { Instant = 5_000_000 + (long)(envoi * 1000) }, TimeSpan.FromSeconds(reception));

    [Fact]
    public void Actions_retardees_par_une_coupure_ignorees()
    {
        Assert.True(Accepter(Appui, 0, 0.05));
        Assert.False(Accepter(Appui, 10, 15));
        Assert.False(Accepter(new Deplacer(1, 2), 11, 15));
        Assert.False(Accepter(new Texte("a"), 12, 15));
        Assert.True(Accepter(Appui, 14.5, 15));
        Assert.True(Accepter(Appui, 20, 20.05));
    }

    [Fact]
    public void Relachements_toujours_acceptes()
    {
        Accepter(Appui, 0, 0);
        Assert.True(Accepter(new Bouton(BoutonSouris.Gauche, false), 10, 15));
        Assert.True(Accepter(new Touche(17, false), 10, 15));
        Assert.False(Accepter(new Touche(17, true), 10, 15));
    }

    [Fact]
    public void Premiere_action_lente_sans_effet_durable()
    {
        Accepter(Appui, 0, 5);
        Assert.True(Accepter(Appui, 10, 10));
        Assert.False(Accepter(Appui, 20, 25));
    }

    [Fact]
    public void Instant_lu_dans_le_message()
    {
        Assert.True(ActionDistante.Lire("""{"t":"molette","d":120,"i":123456789012}""", out var action));
        Assert.Equal(new Molette(120) { Instant = 123456789012 }, action);
        Assert.True(_fraicheur.Accepter(new Molette(120), TimeSpan.Zero));
        Assert.False(ActionDistante.Lire("""{"t":"molette","d":120,"i":"x"}""", out _));
    }
}
