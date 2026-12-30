using Depano.Linux.Reseau;

namespace Depano.Linux.Tests;

public class RouteDirecteTests
{
    private static readonly string[] Routes =
    [
        "Iface\tDestination\tGateway \tFlags\tRefCnt\tUse\tMetric\tMask\t\tMTU\tWindow\tIRTT",
        "tun0\t00000000\t0101080A\t0003\t0\t0\t50\t00000000\t0\t0\t0",
        "wlp2s0\t00000000\t0100000A\t0003\t0\t0\t600\t00000000\t0\t0\t0",
        "enp3s0\t00000000\t0100000A\t0003\t0\t0\t100\t00000000\t0\t0\t0",
        "enp3s0\t0000000A\t00000000\t0001\t0\t0\t10\t00FFFFFF\t0\t0\t0",
    ];

    [Fact]
    public void Vraie_carte_la_plus_prioritaire() =>
        Assert.Equal(new Carte("enp3s0", 100), RouteDirecte.Choisir(Routes, nom => nom != "tun0"));

    [Fact]
    public void Sans_vraie_carte_rien_ne_change() => Assert.Null(RouteDirecte.Choisir(Routes, _ => false));
}
