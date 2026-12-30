using Depano.Commun;
using Depano.Windows.Bureau;
using global::Windows.Win32;
using global::Windows.Win32.UI.Input.KeyboardAndMouse;
using global::Windows.Win32.UI.WindowsAndMessaging;

namespace Depano.Windows.Entrees;

/// <summary>Exécute les actions par SendInput, sur le bureau auquel le fil appelant est rattaché.</summary>
public sealed class SortieWindows(Action? elever = null, Action? redemarrer = null) : ISortie
{
    public void Deplacer(int x, int y)
    {
        PixelsPhysiques.Activer();
        var bureau = new Zone(
            PInvoke.GetSystemMetrics(SYSTEM_METRICS_INDEX.SM_XVIRTUALSCREEN),
            PInvoke.GetSystemMetrics(SYSTEM_METRICS_INDEX.SM_YVIRTUALSCREEN),
            PInvoke.GetSystemMetrics(SYSTEM_METRICS_INDEX.SM_CXVIRTUALSCREEN),
            PInvoke.GetSystemMetrics(SYSTEM_METRICS_INDEX.SM_CYVIRTUALSCREEN));
        var (ax, ay) = Coordonnees.VersAbsolu(x, y, bureau);
        Souris(MOUSE_EVENT_FLAGS.MOUSEEVENTF_MOVE | MOUSE_EVENT_FLAGS.MOUSEEVENTF_ABSOLUTE
            | MOUSE_EVENT_FLAGS.MOUSEEVENTF_VIRTUALDESK, ax, ay);
    }

    public void Bouton(BoutonSouris b, bool enfonce) => Souris((b, enfonce) switch
    {
        (BoutonSouris.Gauche, true) => MOUSE_EVENT_FLAGS.MOUSEEVENTF_LEFTDOWN,
        (BoutonSouris.Gauche, false) => MOUSE_EVENT_FLAGS.MOUSEEVENTF_LEFTUP,
        (_, true) => MOUSE_EVENT_FLAGS.MOUSEEVENTF_RIGHTDOWN,
        (_, false) => MOUSE_EVENT_FLAGS.MOUSEEVENTF_RIGHTUP,
    });

    public void Molette(int delta) => Souris(MOUSE_EVENT_FLAGS.MOUSEEVENTF_WHEEL, donnees: delta);

    public void Touche(ushort code, bool enfoncee)
    {
        KEYBD_EVENT_FLAGS options = 0;
        if (!enfoncee) options |= KEYBD_EVENT_FLAGS.KEYEVENTF_KEYUP;
        if (EstEtendue(code)) options |= KEYBD_EVENT_FLAGS.KEYEVENTF_EXTENDEDKEY;
        var position = (ushort)PInvoke.MapVirtualKey(code, MAP_VIRTUAL_KEY_TYPE.MAPVK_VK_TO_VSC);
        Clavier((VIRTUAL_KEY)code, position, options);
    }

    public void Unicode(char unite, bool enfoncee) => Clavier(0, unite,
        KEYBD_EVENT_FLAGS.KEYEVENTF_UNICODE | (enfoncee ? 0 : KEYBD_EVENT_FLAGS.KEYEVENTF_KEYUP));

    public void Elever() => elever?.Invoke();

    public void Redemarrer() => redemarrer?.Invoke();

    // Page préc., Page suiv., Fin, Origine, flèches, Inser, Suppr, Windows gauche et droite.
    private static bool EstEtendue(ushort code) => code is (>= 0x21 and <= 0x28) or 0x2D or 0x2E or 0x5B or 0x5C;

    private static void Souris(MOUSE_EVENT_FLAGS options, int x = 0, int y = 0, int donnees = 0)
    {
        var entree = new INPUT { type = INPUT_TYPE.INPUT_MOUSE };
        entree.Anonymous.mi = new MOUSEINPUT { dx = x, dy = y, mouseData = unchecked((uint)donnees), dwFlags = options };
        Envoyer(entree);
    }

    private static void Clavier(VIRTUAL_KEY touche, ushort position, KEYBD_EVENT_FLAGS options)
    {
        var entree = new INPUT { type = INPUT_TYPE.INPUT_KEYBOARD };
        entree.Anonymous.ki = new KEYBDINPUT { wVk = touche, wScan = position, dwFlags = options };
        Envoyer(entree);
    }

    private static unsafe void Envoyer(INPUT entree) => PInvoke.SendInput(1, &entree, sizeof(INPUT));
}
