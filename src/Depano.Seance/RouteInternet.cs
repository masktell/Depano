using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;

namespace Depano.Seance;

/// <summary>
/// Prévient quand Internet ne passe plus par la même carte, par exemple parce qu'un VPN vient d'être activé ou
/// coupé. Les liaisons déjà ouvertes sont alors perdues, sans que Windows le signale.
/// </summary>
public sealed class RouteInternet : IDisposable
{
    private readonly Action _changee;
    private readonly Func<IPAddress?> _lire;
    private readonly IPAddress? _depart;
    private int _prevenu;

    public RouteInternet(Action changee) : this(changee, Lire) => NetworkChange.NetworkAddressChanged += Changement;

    internal RouteInternet(Action changee, Func<IPAddress?> lire) => (_changee, _lire, _depart) = (changee, lire, lire());

    private void Changement(object? sender, EventArgs e) => Verifier();

    /// <summary>Hors ligne, il n'y a encore rien de mieux à essayer.</summary>
    internal void Verifier()
    {
        if (_lire() is { } actuelle && !actuelle.Equals(_depart) && Interlocked.Exchange(ref _prevenu, 1) == 0) _changee();
    }

    /// <summary>Adresse de départ choisie par Windows. Rien n'est envoyé.</summary>
    private static IPAddress? Lire()
    {
        try
        {
            using var prise = new Socket(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp);
            prise.Connect(IPAddress.Parse("1.1.1.1"), 53);
            return (prise.LocalEndPoint as IPEndPoint)?.Address;
        }
        catch (SocketException)
        {
            return null;
        }
    }

    public void Dispose() => NetworkChange.NetworkAddressChanged -= Changement;
}
