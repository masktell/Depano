using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using global::Windows.Win32;
using global::Windows.Win32.NetworkManagement.IpHelper;
using global::Windows.Win32.Networking.WinSock;

namespace Depano.Windows.Reseau;

/// <summary>Un index nul signifie que la carte n'a pas cette version d'IP. La priorité la plus basse l'emporte.</summary>
public sealed record CarteReseau(int IndexV4, int IndexV6, bool Materielle, bool Passerelle, int Priorite);

/// <summary>
/// Fait passer une prise UDP par la vraie carte réseau du PC. Un VPN change de port selon le destinataire,
/// ce qui empêche le téléphone de joindre le PC directement.
/// </summary>
public static class RouteDirecte
{
    private const SocketOptionName CarteDeSortie = (SocketOptionName)31; // IP_UNICAST_IF, IPV6_UNICAST_IF

    /// <summary>Sans carte matérielle reliée à une box, comme dans certaines machines virtuelles, ne change rien.</summary>
    public static void Attacher(Socket prise)
    {
        if (Choisir(Lister()) is { } carte) Attacher(prise, carte);
    }

    /// <summary>
    /// Vrai si Internet passe par un VPN. Il peut bloquer l'IPv6, indispensable quand le téléphone est en
    /// réseau mobile.
    /// </summary>
    public static bool VpnActif()
    {
        var cartes = Lister();
        return EstVpn(CarteVersInternet(cartes), cartes);
    }

    internal static bool EstVpn(CarteReseau? sortie, IReadOnlyList<CarteReseau> cartes) =>
        sortie is { Materielle: false } && Choisir(cartes) is not null;

    /// <summary>Demande la route à Windows, sans rien envoyer.</summary>
    private static CarteReseau? CarteVersInternet(IReadOnlyList<CarteReseau> cartes) =>
        PInvoke.GetBestInterface(0x01010101, out var index) == 0 ? cartes.FirstOrDefault(c => c.IndexV4 == (int)index) : null;

    internal static CarteReseau? Choisir(IEnumerable<CarteReseau> cartes) =>
        cartes.Where(c => c is { Materielle: true, Passerelle: true }).MinBy(c => c.Priorite);

    internal static void Attacher(Socket prise, CarteReseau carte)
    {
        try
        {
            if (carte.IndexV4 > 0)
                prise.SetSocketOption(SocketOptionLevel.IP, CarteDeSortie, IPAddress.HostToNetworkOrder(carte.IndexV4));
            if (carte.IndexV6 > 0 && prise.AddressFamily == AddressFamily.InterNetworkV6)
                prise.SetSocketOption(SocketOptionLevel.IPv6, CarteDeSortie, carte.IndexV6);
        }
        catch (SocketException)
        {
            // La carte vient de disparaître : la prochaine connexion choisira la suivante.
        }
    }

    internal static IReadOnlyList<CarteReseau> Lister()
    {
        var cartes = new List<CarteReseau>();
        foreach (var carte in NetworkInterface.GetAllNetworkInterfaces())
        {
            if (carte.OperationalStatus != OperationalStatus.Up) continue;
            var proprietes = carte.GetIPProperties();
            var v4 = carte.Supports(NetworkInterfaceComponent.IPv4) ? proprietes.GetIPv4Properties().Index : 0;
            var v6 = carte.Supports(NetworkInterfaceComponent.IPv6) ? proprietes.GetIPv6Properties().Index : 0;
            if (v4 == 0 && v6 == 0) continue;
            var passerelle = proprietes.GatewayAddresses.Any(p => !p.Address.Equals(IPAddress.Any) && !p.Address.Equals(IPAddress.IPv6Any));
            cartes.Add(new CarteReseau(v4, v6, EstMaterielle(v4 > 0 ? v4 : v6), passerelle, Priorite(v4, v6)));
        }
        return cartes;
    }

    private static unsafe bool EstMaterielle(int index)
    {
        var ligne = new MIB_IF_ROW2 { InterfaceIndex = (uint)index };
        return PInvoke.GetIfEntry2(&ligne) == 0 && ligne.InterfaceAndOperStatusFlags.HardwareInterface;
    }

    private static unsafe int Priorite(int v4, int v6)
    {
        var ligne = new MIB_IPINTERFACE_ROW
        {
            Family = v4 > 0 ? ADDRESS_FAMILY.AF_INET : ADDRESS_FAMILY.AF_INET6,
            InterfaceIndex = (uint)(v4 > 0 ? v4 : v6),
        };
        return PInvoke.GetIpInterfaceEntry(&ligne) == 0 ? (int)ligne.Metric : int.MaxValue;
    }
}
