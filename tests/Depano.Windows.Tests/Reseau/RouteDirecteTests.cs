using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using Depano.Windows.Reseau;

namespace Depano.Windows.Tests.Reseau;

public class RouteDirecteTests
{
    private static readonly CarteReseau Wifi = new(5, 6, Materielle: true, Passerelle: true, Priorite: 60);

    [Fact]
    public void Vpn_ignore_meme_prioritaire() =>
        Assert.Equal(Wifi, RouteDirecte.Choisir([new(9, 9, Materielle: false, Passerelle: true, Priorite: 5), Wifi]));

    [Fact]
    public void Carte_sans_passerelle_ignoree() =>
        Assert.Equal(Wifi, RouteDirecte.Choisir([new(9, 9, Materielle: true, Passerelle: false, Priorite: 5), Wifi]));

    [Fact]
    public void Cable_prefere_au_wifi()
    {
        var cable = new CarteReseau(7, 7, Materielle: true, Passerelle: true, Priorite: 25);
        Assert.Equal(cable, RouteDirecte.Choisir([Wifi, cable]));
    }

    [Fact]
    public void Aucune_carte_materielle() =>
        Assert.Null(RouteDirecte.Choisir([new(9, 9, Materielle: false, Passerelle: true, Priorite: 5)]));

    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public void Prise_attachee_a_la_carte(bool doublePile)
    {
        using var prise = doublePile
            ? new Socket(AddressFamily.InterNetworkV6, SocketType.Dgram, ProtocolType.Udp) { DualMode = true }
            : new Socket(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp);
        prise.Bind(new IPEndPoint(doublePile ? IPAddress.IPv6Any : IPAddress.Any, 0));
        // La carte interne de Windows existe sur tous les PC.
        int v4 = NetworkInterface.LoopbackInterfaceIndex, v6 = NetworkInterface.IPv6LoopbackInterfaceIndex;
        RouteDirecte.Attacher(prise, new CarteReseau(v4, v6, true, true, 1));
        Assert.Equal(v4, prise.GetSocketOption(SocketOptionLevel.IP, (SocketOptionName)31));
        if (doublePile) Assert.Equal(v6, prise.GetSocketOption(SocketOptionLevel.IPv6, (SocketOptionName)31));
    }

    [Theory]
    [InlineData(false, true)]
    [InlineData(true, false)]
    public void Vpn_reconnu(bool materielle, bool attendu) =>
        Assert.Equal(attendu, RouteDirecte.EstVpn(new CarteReseau(9, 9, materielle, false, 5), [Wifi]));

    [Fact]
    public void Machine_virtuelle_sans_carte_materielle() =>
        Assert.False(RouteDirecte.EstVpn(new CarteReseau(9, 9, false, true, 5), []));

    [Fact]
    public void Pc_hors_ligne() => Assert.False(RouteDirecte.EstVpn(null, [Wifi]));

    [Fact]
    public void Carte_disparue()
    {
        using var prise = new Socket(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp);
        RouteDirecte.Attacher(prise, new CarteReseau(999_999, 0, true, true, 1));
        Assert.Equal(0, prise.GetSocketOption(SocketOptionLevel.IP, (SocketOptionName)31));
    }

    [Fact]
    public void Cartes_de_ce_pc_lisibles() => Assert.All(RouteDirecte.Lister(), c => Assert.True(c.IndexV4 > 0 || c.IndexV6 > 0));
}
