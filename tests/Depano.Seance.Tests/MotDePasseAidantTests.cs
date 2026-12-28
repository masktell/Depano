namespace Depano.Seance.Tests;

public class MotDePasseAidantTests
{
    [Fact]
    public void Neuf_caracteres_refuses() =>
        Assert.Throws<ArgumentException>(() => MotDePasseAidant.Creer("123456789"));

    [Fact]
    public void Lettre_decomposee_comptee_une_seule_fois() =>
        Assert.Throws<ArgumentException>(() => MotDePasseAidant.Creer("12345678e\u0301"));

    [Fact]
    public void Accent_compose_ou_decompose_donne_la_meme_cle()
    {
        var sel = new byte[16];
        Assert.Equal(MotDePasseAidant.Deriver("ma cl\u00E9 secr\u00E8te", sel),
            MotDePasseAidant.Deriver("ma cle\u0301 secre\u0300te", sel));
    }

    [Fact]
    public void Creation_conserve_le_sel_et_la_cle_derivee()
    {
        var m = MotDePasseAidant.Creer("dix lettres");
        Assert.Equal(16, m.Sel.Length);
        Assert.Equal(MotDePasseAidant.Deriver("dix lettres", m.Sel), m.Cle);
    }

    [Fact]
    public void Sel_different_a_chaque_creation() =>
        Assert.NotEqual(MotDePasseAidant.Creer("dix lettres").Sel, MotDePasseAidant.Creer("dix lettres").Sel);

    [Fact]
    public void Secret_depend_du_code()
    {
        var m = MotDePasseAidant.Creer("dix lettres");
        Assert.NotEqual(m.Secret("482915"), m.Secret("482916"));
        Assert.Matches("^[0-9a-f]{64}$", m.Secret("482915"));
    }

    [Fact]
    public void Vecteurs_communs()
    {
        var cle = MotDePasseAidant.Deriver(Vecteurs.Texte("motDePasse"), Vecteurs.Octets("sel"));
        Assert.Equal(Vecteurs.Octets("cle"), cle);
        Assert.Equal(Vecteurs.Texte("secret"), new MotDePasseAidant([], cle).Secret(Vecteurs.Texte("code")));
    }
}
