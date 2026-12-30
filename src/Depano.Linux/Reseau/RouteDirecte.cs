using System.Globalization;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;

namespace Depano.Linux.Reseau;

/// <summary>Carte réelle reliée à une box. La priorité la plus basse l'emporte.</summary>
internal sealed record Carte(string Nom, int Priorite);

/// <summary>
/// Fait passer une prise UDP par la vraie carte réseau du PC. Un VPN change de port selon le destinataire,
/// ce qui empêche le téléphone de joindre le PC directement.
/// </summary>
internal static class RouteDirecte
{
    // IP_UNICAST_IF et IPV6_UNICAST_IF : l'adresse de ce PC reste joignable, contrairement à SO_BINDTODEVICE.
    private const int NiveauV4 = 0, NiveauV6 = 41, SortieV4 = 50, SortieV6 = 76;

    public static void Attacher(Socket prise)
    {
        if (Trouver() is not { } carte || carte.GetIPProperties().GetIPv4Properties()?.Index is not { } index) return;
        var valeur = BitConverter.GetBytes(IPAddress.HostToNetworkOrder(index));
        Regler(prise, NiveauV4, SortieV4, valeur);
        if (prise.AddressFamily == AddressFamily.InterNetworkV6) Regler(prise, NiveauV6, SortieV6, valeur);
    }

    /// <summary>Adresse de ce PC que la prise attachée peut joindre.</summary>
    public static IPAddress AdresseLocale() => Trouver()?.GetIPProperties().UnicastAddresses.Select(a => a.Address)
        .FirstOrDefault(a => a.AddressFamily == AddressFamily.InterNetwork) ?? IPAddress.Loopback;

    private static NetworkInterface? Trouver()
    {
        try
        {
            var carte = Choisir(File.ReadLines("/proc/net/route"), nom => Directory.Exists($"/sys/class/net/{nom}/device"));
            return carte is null ? null : NetworkInterface.GetAllNetworkInterfaces().FirstOrDefault(c => c.Name == carte.Nom);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException or NetworkInformationException)
        {
            return null;
        }
    }

    /// <summary>Lit les routes du système : nom, destination, box, options, …, priorité en 7e position, masque.</summary>
    internal static Carte? Choisir(IEnumerable<string> routes, Func<string, bool> materielle) => routes.Skip(1)
        .Select(l => l.Split('\t', StringSplitOptions.TrimEntries))
        .Where(c => c.Length > 7 && c[1] == "00000000" && c[7] == "00000000" && c[2] != "00000000" && materielle(c[0]))
        .Select(c => new Carte(c[0], int.Parse(c[6], CultureInfo.InvariantCulture))).MinBy(c => c.Priorite);

    private static void Regler(Socket prise, int niveau, int option, byte[] valeur)
    {
        try
        {
            prise.SetRawSocketOption(niveau, option, valeur);
        }
        catch (SocketException)
        {
            // La carte vient de disparaître : la prochaine connexion choisira la suivante.
        }
    }
}
