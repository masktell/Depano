using System.Net;

namespace Depano.Seance.Tests;

public class RouteInternetTests
{
    [Fact]
    public void Previent_une_fois_quand_la_carte_change()
    {
        IPAddress? adresse = IPAddress.Parse("192.0.2.1");
        var fois = 0;
        using var route = new RouteInternet(() => fois++, () => adresse);
        route.Verifier();
        adresse = null;
        route.Verifier();
        Assert.Equal(0, fois);
        adresse = IPAddress.Parse("198.51.100.1");
        route.Verifier();
        route.Verifier();
        Assert.Equal(1, fois);
    }
}
