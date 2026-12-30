using System.Net.Sockets;

namespace Depano.Interface;

/// <summary>Une seule fenêtre à la fois. Un second lancement rappelle la première.</summary>
internal sealed class InstanceUnique : IDisposable
{
    private readonly Socket _ecoute;
    private readonly string _adresse;

    private InstanceUnique(Socket ecoute, string adresse, Action rappel)
    {
        (_ecoute, _adresse) = (ecoute, adresse);
        _ = Ecouter(rappel);
    }

    /// <summary>Renvoie null si Dépano est déjà ouvert.</summary>
    public static InstanceUnique? Ouvrir(Action rappel, string? dossier = null)
    {
        // Ce dossier n'est accessible qu'à l'utilisateur.
        dossier ??= Environment.GetEnvironmentVariable("XDG_RUNTIME_DIR") is { Length: > 0 } d ? d
            : Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
        var adresse = Path.Combine(dossier, "depano-c.sock");
        using (var appel = Creer())
        {
            try
            {
                appel.Connect(new UnixDomainSocketEndPoint(adresse));
                return null;
            }
            catch (SocketException)
            {
                // Personne n'écoute : l'adresse a pu rester après un arrêt brutal.
                File.Delete(adresse);
            }
        }
        var ecoute = Creer();
        ecoute.Bind(new UnixDomainSocketEndPoint(adresse));
        ecoute.Listen();
        return new InstanceUnique(ecoute, adresse, rappel);
    }

    private static Socket Creer() => new(AddressFamily.Unix, SocketType.Stream, ProtocolType.Unspecified);

    private async Task Ecouter(Action rappel)
    {
        try
        {
            while (true)
            {
                (await _ecoute.AcceptAsync()).Dispose();
                rappel();
            }
        }
        catch (Exception e) when (e is SocketException or ObjectDisposedException)
        {
        }
    }

    public void Dispose()
    {
        _ecoute.Dispose();
        File.Delete(_adresse);
    }
}
