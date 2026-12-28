using System.Text;

namespace Depano.Conduite;

/// <summary>Lit des lignes UTF-8 sans dépasser une taille, quoi qu'envoie l'autre côté.</summary>
public sealed class LignesBornees(Stream flux, int tailleMaximum)
{
    private readonly byte[] _tampon = new byte[tailleMaximum + 1];
    private int _taille;

    /// <summary>Renvoie null à la fin du flux. Lève InvalidDataException pour une ligne trop longue.</summary>
    public async Task<string?> Lire(CancellationToken arret)
    {
        while (true)
        {
            var fin = _tampon.AsSpan(0, _taille).IndexOf((byte)'\n');
            if (fin >= 0)
            {
                var ligne = Encoding.UTF8.GetString(_tampon, 0, fin);
                _tampon.AsSpan(fin + 1, _taille - fin - 1).CopyTo(_tampon);
                _taille -= fin + 1;
                return ligne;
            }
            if (_taille == _tampon.Length) throw new InvalidDataException("Ligne trop longue");
            var lus = await flux.ReadAsync(_tampon.AsMemory(_taille), arret);
            if (lus == 0) return null;
            _taille += lus;
        }
    }
}
