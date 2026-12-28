namespace Depano.Windows.Entrees;

public interface ISortie
{
    void Deplacer(int x, int y);
    void Bouton(BoutonSouris b, bool enfonce);
    void Molette(int delta);
    void Touche(ushort code, bool enfoncee);
    void Unicode(char unite, bool enfoncee);
    void Elever();
    void Redemarrer();
}

/// <summary>Exécute les actions et retient ce qui est enfoncé. À utiliser depuis un seul fil.</summary>
public sealed class Injecteur(ISortie sortie, Action pauseTexte)
{
    // Envoyés en rafale, les caractères sont remplacés par le dernier dans certains programmes.
    private const int PauseTexteMs = 20;

    public Injecteur(ISortie sortie) : this(sortie, () => Thread.Sleep(PauseTexteMs)) { }

    /// <summary>Coin haut gauche de l'écran affiché : les positions reçues en partent.</summary>
    public (int X, int Y) Origine { get; set; }

    private readonly HashSet<ushort> _touches = [];
    private readonly HashSet<BoutonSouris> _boutons = [];

    /// <summary>L'arrêt interrompt l'écriture d'un texte après le caractère en cours.</summary>
    public void Executer(ActionDistante a, CancellationToken arret = default)
    {
        switch (a)
        {
            case Deplacer d:
                sortie.Deplacer(Origine.X + d.X, Origine.Y + d.Y);
                break;
            case Bouton b:
                // Un relâchement seul suffirait à ouvrir un menu.
                if (b.Enfonce) _boutons.Add(b.Quel); else if (!_boutons.Remove(b.Quel)) break;
                sortie.Bouton(b.Quel, b.Enfonce);
                break;
            case Molette m:
                sortie.Molette(m.Delta);
                break;
            case Touche t:
                if (t.Enfoncee) _touches.Add(t.Code); else if (!_touches.Remove(t.Code)) break;
                sortie.Touche(t.Code, t.Enfoncee);
                break;
            case Texte t:
                foreach (var unite in t.Valeur)
                {
                    if (arret.IsCancellationRequested) return;
                    sortie.Unicode(unite, true);
                    sortie.Unicode(unite, false);
                    pauseTexte();
                }
                break;
            case Elever:
                sortie.Elever();
                break;
            case Redemarrer:
                sortie.Redemarrer();
                break;
        }
    }

    public void ToutRelacher()
    {
        foreach (var code in _touches) sortie.Touche(code, false);
        _touches.Clear();
        foreach (var bouton in _boutons) sortie.Bouton(bouton, false);
        _boutons.Clear();
    }
}
