using Depano.Commun;
using Depano.Windows.Entrees;

namespace Depano.Windows.Tests.Entrees;

public class InjecteurTests
{
    private sealed class SortieFictive : ISortie
    {
        public List<string> Appels { get; } = [];
        private static string Sens(bool bas) => bas ? "bas" : "haut";
        public void Deplacer(int x, int y) => Appels.Add($"deplacer {x} {y}");
        public void Bouton(BoutonSouris b, bool enfonce) => Appels.Add($"bouton {b} {Sens(enfonce)}");
        public void Molette(int delta) => Appels.Add($"molette {delta}");
        public void Touche(ushort code, bool enfoncee) => Appels.Add($"touche {code} {Sens(enfoncee)}");
        public void Unicode(char unite, bool enfoncee) => Appels.Add($"unicode {(int)unite:X4} {Sens(enfoncee)}");
        public void Elever() => Appels.Add("elever");
        public void Redemarrer() => Appels.Add("redemarrer");
    }

    [Fact]
    public void Accent_et_emoji_envoyes_en_unicode()
    {
        var s = new SortieFictive();
        new Injecteur(s).Executer(new Texte("é😀"));
        Assert.Equal(new[] { "unicode 00E9 bas", "unicode 00E9 haut",
            "unicode D83D bas", "unicode D83D haut",
            "unicode DE00 bas", "unicode DE00 haut" }, s.Appels);
    }

    [Fact]
    public void Texte_marque_une_pause_apres_chaque_caractere()
    {
        var s = new SortieFictive();
        new Injecteur(s, () => s.Appels.Add("pause")).Executer(new Texte("à€"));
        Assert.Equal(new[] { "unicode 00E0 bas", "unicode 00E0 haut", "pause",
            "unicode 20AC bas", "unicode 20AC haut", "pause" }, s.Appels);
    }

    [Fact]
    public void Texte_interruptible()
    {
        var s = new SortieFictive();
        using var arret = new CancellationTokenSource();
        var pauses = 0;
        new Injecteur(s, () => { if (++pauses == 2) arret.Cancel(); }).Executer(new Texte("abcd"), arret.Token);
        Assert.Equal(new[] { "unicode 0061 bas", "unicode 0061 haut", "unicode 0062 bas", "unicode 0062 haut" }, s.Appels);
    }

    [Fact]
    public void Souris_et_demandes_transmises()
    {
        var s = new SortieFictive();
        var i = new Injecteur(s);
        i.Executer(new Deplacer(3, 4));
        i.Executer(new Molette(-120));
        i.Executer(new Elever());
        i.Executer(new Redemarrer());
        Assert.Equal(new[] { "deplacer 3 4", "molette -120", "elever", "redemarrer" }, s.Appels);
    }

    [Fact]
    public void Ecran_a_gauche_du_principal()
    {
        var s = new SortieFictive();
        new Injecteur(s) { Origine = (-1920, 0) }.Executer(new Deplacer(10, 10));
        Assert.Equal(["deplacer -1910 10"], s.Appels);
    }

    [Fact]
    public void Relachement_sans_appui_ignore()
    {
        var s = new SortieFictive();
        var i = new Injecteur(s);
        i.Executer(new Bouton(BoutonSouris.Droit, false));
        i.Executer(new Touche(17, false));
        Assert.Empty(s.Appels);
    }

    [Fact]
    public void Tout_relacher_ne_relache_que_ce_qui_est_enfonce()
    {
        var s = new SortieFictive();
        var i = new Injecteur(s);
        i.Executer(new Touche(17, true));
        i.Executer(new Touche(65, true));
        i.Executer(new Touche(65, false));
        i.Executer(new Bouton(BoutonSouris.Gauche, true));
        s.Appels.Clear();
        i.ToutRelacher();
        i.ToutRelacher();
        Assert.Equal(new[] { "touche 17 haut", "bouton Gauche haut" }, s.Appels);
    }
}
