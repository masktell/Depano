using System.Runtime.InteropServices;
using global::Windows.Win32;
using global::Windows.Win32.Foundation;
using global::Windows.Win32.System.StationsAndDesktops;

namespace Depano.Windows.Bureau;

/// <summary>
/// Rattache un fil au bureau qui reçoit les actions : « Default » en temps normal,
/// « Winlogon » pour une demande administrateur ou l'écran verrouillé.
/// Chaque fil possède sa propre instance et ne crée aucune fenêtre.
/// </summary>
public sealed class BureauActif : IDisposable
{
    private const uint AccesMaximal = 0x02000000; // MAXIMUM_ALLOWED
    private readonly HDESK _origine = PInvoke.GetThreadDesktop(PInvoke.GetCurrentThreadId());
    private HDESK _bureau;

    public string Nom { get; private set; } = "";

    /// <summary>Faux quand Windows refuse l'accès au bureau affiché.</summary>
    public bool Accessible { get; private set; } = true;

    /// <summary>Renvoie true si le bureau actif a changé. Pendant une transition, renvoie false.</summary>
    public bool Suivre()
    {
        var candidat = PInvoke.OpenInputDesktop(0, false, (DESKTOP_ACCESS_FLAGS)AccesMaximal);
        if (candidat.IsNull) return Accessible = false;

        var nom = LireNom(candidat);
        var change = nom != Nom;
        Accessible = !change || PInvoke.SetThreadDesktop(candidat);
        if (!change || !Accessible)
        {
            PInvoke.CloseDesktop(candidat);
            return false;
        }

        if (!_bureau.IsNull) PInvoke.CloseDesktop(_bureau);
        _bureau = candidat;
        Nom = nom;
        return true;
    }

    public void Dispose()
    {
        if (_bureau.IsNull) return;
        PInvoke.SetThreadDesktop(_origine);
        PInvoke.CloseDesktop(_bureau);
        _bureau = default;
    }

    private static unsafe string LireNom(HDESK bureau)
    {
        Span<char> nom = stackalloc char[256];
        uint octets;
        fixed (char* p = nom)
        {
            if (!PInvoke.GetUserObjectInformation((HANDLE)bureau.Value,
                    USER_OBJECT_INFORMATION_INDEX.UOI_NAME, p, (uint)(nom.Length * sizeof(char)), &octets))
                return "";
        }
        return new string(nom[..((int)octets / sizeof(char))]).TrimEnd('\0');
    }
}
