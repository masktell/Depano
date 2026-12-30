using Depano.Commun;
using Depano.Linux.Wayland;
using Depano.Linux.X11;

namespace Depano.Linux.Tests;

public class SaisieTests
{
    [Theory]
    [InlineData('A', 0x61u)]
    [InlineData('5', 0x35u)]
    [InlineData(0x0D, 0xFF0Du)]
    [InlineData(0x11, 0xFFE3u)]
    [InlineData(0x5B, 0xFFEBu)]
    [InlineData(0x70, 0xFFBEu)]
    [InlineData(0x7B, 0xFFC9u)]
    [InlineData(0x25, 0xFF51u)]
    [InlineData(0x28, 0xFF54u)]
    public void Touche_traduite(int windows, uint linux) => Assert.Equal(linux, Clavier.Touche((ushort)windows));

    [Fact]
    public void Touche_inconnue_ignoree() => Assert.Null(Clavier.Touche(0x07));

    [Theory]
    [InlineData('é', 0xE9u)]
    [InlineData('€', 0x010020ACu)]
    [InlineData('œ', 0x01000153u)]
    [InlineData(0x1F600, 0x0101F600u)]
    [InlineData('\n', 0xFF0Du)]
    public void Caractere_traduit(int unicode, uint symbole) => Assert.Equal(symbole, Clavier.Caractere(unicode));

    [Theory]
    [InlineData(0x1B)]
    [InlineData(0x7F)]
    [InlineData(0xD83D)]
    public void Caractere_sans_touche(int unicode) => Assert.Null(Clavier.Caractere(unicode));

    [Fact]
    public void Emoji_reuni_et_moitie_seule_ignoree()
    {
        var a = new Assembleur();
        Assert.Null(a.Ajouter('\uD83D'));
        Assert.Equal(0x1F600, a.Ajouter('\uDE00'));
        Assert.Null(a.Ajouter('\uDE00'));
        Assert.Null(a.Ajouter('\uD83D'));
        Assert.Equal('a', a.Ajouter('a'));
        Assert.Null(a.Ajouter('\uDE00'));
    }

    [Fact]
    public void Molette_par_crans()
    {
        var m = new Molette();
        Assert.Equal([0, 1, 0, -2], new[] { 60, 60, -119, -121 }.Select(m.Ajouter));
    }

    [Fact]
    public void Position_ramenee_a_la_taille_logique()
    {
        var ecran = new EcranPartage(7, 1280, 720) { Pixels = (2560, 1440) };
        Assert.Equal((640d, 360d), ecran.Situer(1280, 720));
        Assert.Equal((0d, 719.5d), ecran.Situer(-5, 9999));
        Assert.Equal((10d, 20d), new EcranPartage(7, 0, 0).Situer(10, 20));
    }

    [Fact]
    public void Ecran_principal_en_premier()
    {
        var (a, b, vide) = (new Zone(0, 0, 1920, 1080), new Zone(1920, 0, 1280, 1024), new Zone(0, 0, 0, 0));
        Assert.Equal([b, a], CaptureX11.Ordonner([(a, false), (vide, false), (b, true)]));
    }

    [Theory]
    [InlineData('a', true)]
    [InlineData('A', true)]
    [InlineData('@', false)]
    [InlineData('é', false)]
    [InlineData('œ', false)]
    public void Caractere_tape_ou_colle(char caractere, bool tape)
    {
        // Deux dispositions : seule la première a une touche « é ». « @ » demande AltGr.
        ulong[] table = ['a', 'A', 'a', 'A', '@', 0, 0, 0, 0xE9, '2', '2', '@', 0, 0, 0, 0];
        Assert.Equal(tape, PressePapiers.SeTape(table, 8, caractere));
    }
}
