using Depano.Commun;

namespace Depano.Linux;

/// <summary>Traduit les touches de Windows, qu'envoie l'aidant, vers celles de Linux (« keysym »).</summary>
internal static class Clavier
{
    public static uint? Touche(ushort code) => code switch
    {
        >= 'A' and <= 'Z' => (uint)(code + 32),
        >= '0' and <= '9' => code,
        >= 0x70 and <= 0x87 => (uint)(0xFFBE + code - 0x70), // F1 à F24
        >= 0x60 and <= 0x69 => (uint)(0xFFB0 + code - 0x60), // Pavé numérique
        0x08 => 0xFF08, 0x09 => 0xFF09, 0x0D => 0xFF0D, 0x13 => 0xFF13, 0x14 => 0xFFE5, 0x1B => 0xFF1B, 0x20 => 0x20,
        0x21 => 0xFF55, 0x22 => 0xFF56, 0x23 => 0xFF57, 0x24 => 0xFF50,
        0x25 => 0xFF51, 0x26 => 0xFF52, 0x27 => 0xFF53, 0x28 => 0xFF54,
        0x2C => 0xFF61, 0x2D => 0xFF63, 0x2E => 0xFFFF,
        0x10 or 0xA0 => 0xFFE1, 0xA1 => 0xFFE2, 0x11 or 0xA2 => 0xFFE3, 0xA3 => 0xFFE4, 0x12 or 0xA4 => 0xFFE9, 0xA5 => 0xFE03,
        0x5B => 0xFFEB, 0x5C => 0xFFEC, 0x5D => 0xFF67,
        _ => null,
    };

    /// <summary>Renvoie null pour un caractère sans touche possible.</summary>
    public static uint? Caractere(int unicode) => unicode switch
    {
        '\n' or '\r' => 0xFF0D,
        '\t' => 0xFF09,
        '\b' => 0xFF08,
        < 0x20 or (>= 0x7F and < 0xA0) or (>= 0xD800 and <= 0xDFFF) => null,
        <= 0xFF => (uint)unicode,
        _ => 0x01000000u + (uint)unicode,
    };
}

/// <summary>Réunit les deux moitiés d'un caractère comme un emoji, que l'aidant envoie l'une après l'autre.</summary>
internal sealed class Assembleur
{
    private char _debut;

    public int? Ajouter(char unite)
    {
        if (char.IsHighSurrogate(unite))
        {
            _debut = unite;
            return null;
        }
        var debut = _debut;
        _debut = default;
        if (!char.IsLowSurrogate(unite)) return unite;
        return char.IsHighSurrogate(debut) ? char.ConvertToUtf32(debut, unite) : null;
    }
}
