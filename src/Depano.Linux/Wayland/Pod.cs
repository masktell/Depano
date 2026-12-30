using System.Buffers.Binary;

namespace Depano.Linux.Wayland;

/// <summary>Écrit et lit les réglages au format de PipeWire, « SPA POD » : taille, type, contenu aligné sur 8 octets.</summary>
internal static class Pod
{
    public const uint ObjetFormat = 0x40003, ObjetTampons = 0x40004;
    public const uint FormatsPossibles = 3, FormatChoisi = 4, Tampons = 5;
    public const uint Media = 1, SousMedia = 2, Pixels = 0x20001, Taille = 0x20003, Cadence = 0x20004, TypesTampon = 6;
    public const uint Bgrx = 8, Bgra = 12;
    private const uint TypeId = 3, TypeEntier = 4, TypeRectangle = 10, TypeFraction = 11, TypeObjet = 15, TypeChoix = 19;
    private const uint Intervalle = 1, Liste = 3, Drapeaux = 4;

    /// <summary>Images que Dépano sait lire : couleurs sur 32 bits, de toute taille, en mémoire ordinaire.</summary>
    public static byte[] Formats(uint imagesParSeconde) => Objet(ObjetFormat, FormatsPossibles,
        (Media, Valeur(TypeId, 2)), (SousMedia, Valeur(TypeId, 1)),
        (Pixels, Choix(Liste, TypeId, [Bgrx], [Bgrx], [Bgra])),
        (Taille, Choix(Intervalle, TypeRectangle, [1920, 1080], [1, 1], [16384, 16384])),
        (Cadence, Choix(Intervalle, TypeFraction, [imagesParSeconde, 1], [0, 1], [1000, 1])));

    public static byte[] Memoire(uint types) => Objet(ObjetTampons, Tampons, (TypesTampon, Choix(Drapeaux, TypeEntier, [types])));

    /// <summary>Taille de l'image dans un format choisi par le bureau.</summary>
    public static (int Largeur, int Hauteur)? LireTaille(ReadOnlySpan<byte> pod)
    {
        if (pod.Length < 16 || Lire(pod, 4) != TypeObjet) return null;
        var fin = Math.Min(pod.Length, 8 + (int)Lire(pod, 0));
        for (var i = 16; i + 16 <= fin; i += 16 + Aligner((int)Lire(pod, i + 8)))
        {
            if (Lire(pod, i) != Taille) continue;
            var valeur = Lire(pod, i + 12) == TypeChoix ? i + 32 : i + 16;
            return valeur + 8 <= fin ? ((int)Lire(pod, valeur), (int)Lire(pod, valeur + 4)) : null;
        }
        return null;
    }

    private static uint Lire(ReadOnlySpan<byte> pod, int position) => BinaryPrimitives.ReadUInt32LittleEndian(pod[position..]);

    private static byte[] Objet(uint type, uint identifiant, params (uint Cle, byte[] Valeur)[] proprietes) =>
        Entourer(TypeObjet, [.. Mots(type, identifiant), .. proprietes.SelectMany(p => (byte[])[.. Mots(p.Cle, 0), .. p.Valeur])]);

    private static byte[] Valeur(uint type, params uint[] mots) => Entourer(type, Mots(mots));

    private static byte[] Choix(uint sorte, uint type, params uint[][] valeurs) =>
        Entourer(TypeChoix, [.. Mots(sorte, 0, (uint)valeurs[0].Length * 4, type), .. valeurs.SelectMany(v => Mots(v))]);

    private static byte[] Entourer(uint type, byte[] contenu) =>
        [.. Mots((uint)contenu.Length, type), .. contenu, .. new byte[Aligner(contenu.Length) - contenu.Length]];

    private static int Aligner(int taille) => (taille + 7) & ~7;

    private static byte[] Mots(params uint[] mots)
    {
        var octets = new byte[mots.Length * 4];
        for (var i = 0; i < mots.Length; i++) BinaryPrimitives.WriteUInt32LittleEndian(octets.AsSpan(i * 4), mots[i]);
        return octets;
    }
}
