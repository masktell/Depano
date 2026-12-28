using System.Threading;

namespace Depano.Interface;

/// <summary>Une seule fenêtre à la fois. Un second lancement rappelle la première.</summary>
internal sealed class InstanceUnique : IDisposable
{
    private readonly EventWaitHandle _appel;
    private readonly RegisteredWaitHandle _attente;

    private InstanceUnique(EventWaitHandle appel, Action rappel)
    {
        _appel = appel;
        _attente = ThreadPool.RegisterWaitForSingleObject(appel, (_, _) => rappel(), null, Timeout.Infinite, executeOnlyOnce: false);
    }

    /// <summary>
    /// Renvoie null si Dépano est déjà ouvert. Lève UnauthorizedAccessException s'il l'est en administrateur
    /// et que ce lancement-ci ne l'est pas.
    /// </summary>
    public static InstanceUnique? Ouvrir(string nom, Action rappel)
    {
        var appel = new EventWaitHandle(false, EventResetMode.AutoReset, $@"Local\{nom}", out var premiere);
        if (premiere) return new InstanceUnique(appel, rappel);
        appel.Set();
        appel.Dispose();
        return null;
    }

    public void Dispose()
    {
        _attente.Unregister(null);
        _appel.Dispose();
    }
}
