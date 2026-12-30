using Depano.Commun;
using static Depano.Linux.X11.Bibliotheque;

namespace Depano.Linux.X11;

/// <summary>Souris et clavier par l'extension XTEST. À utiliser depuis un seul fil.</summary>
public sealed unsafe class SortieX11 : ISortie, IDisposable
{
    // Le temps que les programmes apprennent le nouveau caractère de la touche prêtée.
    private const int PauseTouchePretee = 30;
    private readonly nint _affichage;
    private readonly Assembleur _assembleur = new();
    private readonly Molette _molette = new();
    private readonly Action? _redemarrer;
    private byte _pretee;
    private uint _pretePour;

    public SortieX11(Action? redemarrer = null)
    {
        _redemarrer = redemarrer;
        _affichage = XOpenDisplay(null);
        if (_affichage == 0) throw new InvalidOperationException("Affichage X11 inaccessible");
    }

    public void Deplacer(int x, int y) => Faire(XTestFakeMotionEvent(_affichage, -1, x, y, 0));

    public void Bouton(BoutonSouris b, bool enfonce) => Faire(XTestFakeButtonEvent(_affichage, b == BoutonSouris.Gauche ? 1u : 3u, enfonce ? 1 : 0, 0));

    void ISortie.Molette(int delta)
    {
        for (var crans = _molette.Ajouter(delta); crans != 0; crans -= Math.Sign(crans))
        {
            var bouton = crans > 0 ? 4u : 5u;
            _ = XTestFakeButtonEvent(_affichage, bouton, 1, 0);
            Faire(XTestFakeButtonEvent(_affichage, bouton, 0, 0));
        }
    }

    public void Touche(ushort code, bool enfoncee)
    {
        if (Clavier.Touche(code) is { } symbole && XKeysymToKeycode(_affichage, symbole) is var touche and not 0) Appuyer(touche, enfoncee);
    }

    public void Unicode(char unite, bool enfoncee)
    {
        if (!enfoncee || _assembleur.Ajouter(unite) is not { } caractere || Clavier.Caractere(caractere) is not { } symbole) return;
        if (symbole is 0xFF0D or 0xFF09 or 0xFF08)
        {
            Taper(XKeysymToKeycode(_affichage, symbole));
            return;
        }
        // Une touche libre reçoit le caractère : le résultat ne dépend ni de la disposition du clavier, ni de Maj.
        if (!Preter(symbole)) return;
        Taper(_pretee);
    }

    public void Elever() { }

    public void Redemarrer() => _redemarrer?.Invoke();

    public void Dispose()
    {
        if (_affichage == 0) return;
        if (_pretee != 0) Associer(0);
        _ = XCloseDisplay(_affichage);
    }

    private bool Preter(uint symbole)
    {
        if (_pretee == 0 && !ChercherToucheLibre()) return false;
        if (_pretePour == symbole) return true;
        Associer(symbole);
        Thread.Sleep(PauseTouchePretee);
        return true;
    }

    private bool ChercherToucheLibre()
    {
        _ = XDisplayKeycodes(_affichage, out var minimum, out var maximum);
        var table = XGetKeyboardMapping(_affichage, (byte)minimum, maximum - minimum + 1, out var parTouche);
        if (table is null) return false;
        for (var touche = maximum; touche >= minimum && _pretee == 0; touche--)
        {
            var libre = true;
            for (var i = 0; i < parTouche; i++) libre &= table[(touche - minimum) * parTouche + i] == 0;
            if (libre) _pretee = (byte)touche;
        }
        _ = XFree((nint)table);
        return _pretee != 0;
    }

    private void Associer(uint symbole)
    {
        const int positions = 8;
        var symboles = stackalloc ulong[positions];
        for (var i = 0; i < positions; i++) symboles[i] = symbole;
        _ = XChangeKeyboardMapping(_affichage, _pretee, positions, symboles, 1);
        _ = XSync(_affichage, 0);
        _pretePour = symbole;
    }

    private void Taper(byte touche)
    {
        if (touche == 0) return;
        Appuyer(touche, true);
        Appuyer(touche, false);
    }

    private void Appuyer(byte touche, bool enfoncee) => Faire(XTestFakeKeyEvent(_affichage, touche, enfoncee ? 1 : 0, 0));

    private void Faire(int resultat) => _ = XFlush(_affichage) + resultat;
}
