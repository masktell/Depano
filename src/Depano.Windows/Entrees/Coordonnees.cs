namespace Depano.Windows.Entrees;

/// <summary>Rectangle en pixels physiques, dans le repère du bureau virtuel.</summary>
public readonly record struct Zone(int X, int Y, int Largeur, int Hauteur);

public static class Coordonnees
{
    private const int Maximum = 65535;

    /// <summary>Convertit une position en pixels vers les coordonnées absolues de SendInput.</summary>
    public static (int X, int Y) VersAbsolu(int x, int y, Zone bureauVirtuel) =>
        (Axe(x, bureauVirtuel.X, bureauVirtuel.Largeur),
         Axe(y, bureauVirtuel.Y, bureauVirtuel.Hauteur));

    private static int Axe(int position, int origine, int taille)
    {
        if (taille <= 1) return 0;
        var relative = Math.Clamp((long)position - origine, 0, taille - 1);
        return (int)Math.Round(relative * (double)Maximum / (taille - 1));
    }
}
