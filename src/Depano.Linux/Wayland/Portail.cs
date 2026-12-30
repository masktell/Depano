using System.Diagnostics;
using System.Runtime.InteropServices;
using Depano.Commun;
using Microsoft.Win32.SafeHandles;
using Tmds.DBus.Protocol;

namespace Depano.Linux.Wayland;

/// <summary>Écran partagé par le parent. La taille logique est celle que le bureau utilise pour la souris.</summary>
internal sealed class EcranPartage(uint numero, int largeurLogique, int hauteurLogique)
{
    private (int Largeur, int Hauteur) _pixels = (largeurLogique, hauteurLogique);

    public uint Numero => numero;

    /// <summary>Taille de l'image reçue, plus grande que la taille logique sur un écran agrandi.</summary>
    public (int Largeur, int Hauteur) Pixels
    {
        get { lock (this) return _pixels; }
        set { lock (this) _pixels = value; }
    }

    public (double X, double Y) Situer(int x, int y)
    {
        var (largeur, hauteur) = Pixels;
        double Axe(int position, int pixels, int logique) =>
            pixels <= 0 || logique <= 0 ? position : Math.Clamp(position, 0, pixels - 1) * (double)logique / pixels;
        return (Axe(x, largeur, largeurLogique), Axe(y, hauteur, hauteurLogique));
    }
}

/// <summary>
/// Sous Wayland, seul le bureau peut montrer l'écran et commander la souris, après avoir demandé son accord au
/// parent. Cette classe passe par son guichet commun à tous les bureaux, « xdg-desktop-portal ».
/// </summary>
internal sealed class Portail : IDisposable
{
    private const string Service = "org.freedesktop.portal.Desktop", Objet = "/org/freedesktop/portal/desktop";
    private const string Commande = "org.freedesktop.portal.RemoteDesktop", Partage = "org.freedesktop.portal.ScreenCast";
    private const int ReponseMs = 1000, AppuiMs = 30;
    private const uint ClavierEtSouris = 3, EcranEntier = 1, PointeurCache = 1, GarderAccord = 2;
    private readonly DBusConnection _bus = new(DBusAddress.Session ?? throw new InvalidOperationException("Bureau sans D-Bus"));
    private readonly TaskCompletionSource _fermee = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private string _session = "";
    private long _dernierAppui;

    public IReadOnlyList<EcranPartage> Ecrans { get; private set; } = [];

    /// <summary>Faux si le parent a permis de voir l'écran, mais pas de s'en servir.</summary>
    public bool PeutAgir { get; private set; }

    /// <summary>Terminée si le parent arrête le partage depuis son bureau.</summary>
    public Task Fermee => _fermee.Task;

    /// <summary>
    /// Dure jusqu'à la réponse du parent. Renvoie null s'il refuse. <paramref name="fichierAccord"/> garde l'accord :
    /// la fois suivante, le bureau ne le redemande pas. Un parent peut oublier de permettre la prise en main, qui
    /// n'est pas cochée d'avance : la question lui est alors reposée une fois.
    /// </summary>
    public static async Task<Portail?> Ouvrir(string fichierAccord, CancellationToken arret)
    {
        var premier = await Essayer(fichierAccord, arret);
        if (premier is not { PeutAgir: false }) return premier;
        premier.Dispose();
        return await Essayer(fichierAccord, arret);
    }

    private static async Task<Portail?> Essayer(string fichierAccord, CancellationToken arret)
    {
        var portail = new Portail();
        try
        {
            if (await portail.Demander(fichierAccord, arret)) return portail;
        }
        catch
        {
            portail.Dispose();
            throw;
        }
        portail.Dispose();
        return null;
    }

    private async Task<bool> Demander(string fichierAccord, CancellationToken arret)
    {
        await _bus.ConnectAsync();
        var version = await LireVersion();
        var creation = await Appeler(Commande, "CreateSession", "a{sv}", null, false, new() { ["session_handle_token"] = Jeton() }, arret);
        if (creation is null) return false;
        _session = creation["session_handle"].GetString();
        _ = await _bus.WatchSignalAsync(Service, _session, "org.freedesktop.portal.Session", "Closed",
            (Notification _) => { _fermee.TrySetResult(); }, ObserverFlags.EmitOnConnectionClosed, false, null);

        var appareils = new Dictionary<string, VariantValue> { ["types"] = ClavierEtSouris };
        if (version >= 2)
        {
            appareils["persist_mode"] = GarderAccord;
            if (LireAccord(fichierAccord) is { } accord) appareils["restore_token"] = accord;
        }
        if (await Appeler(Commande, "SelectDevices", "oa{sv}", _session, false, appareils, arret) is null) return false;
        if (await Appeler(Partage, "SelectSources", "oa{sv}", _session, false,
                new() { ["types"] = EcranEntier, ["multiple"] = true, ["cursor_mode"] = PointeurCache }, arret) is null) return false;
        if (await Appeler(Commande, "Start", "osa{sv}", _session, true, [], arret) is not { } accorde) return false;

        PeutAgir = accorde.TryGetValue("devices", out var d) && (d.GetUInt32() & ClavierEtSouris) == ClavierEtSouris;
        // Un accord pour regarder seulement n'est pas gardé : il vaudrait aussi pour les séances suivantes.
        if (!PeutAgir) File.Delete(fichierAccord);
        else if (accorde.TryGetValue("restore_token", out var nouveau)) EcrireAccord(fichierAccord, nouveau.GetString());
        if (!accorde.TryGetValue("streams", out var flux)) return false;
        var ecrans = new List<(int X, int Y, EcranPartage Ecran)>();
        for (var i = 0; i < flux.Count; i++)
        {
            var details = flux.GetItem(i).GetItem(1).GetDictionary<string, VariantValue>();
            var (x, y) = Paire(details, "position");
            var (largeur, hauteur) = Paire(details, "size");
            ecrans.Add((x, y, new EcranPartage(flux.GetItem(i).GetItem(0).GetUInt32(), largeur, hauteur)));
        }
        Ecrans = [.. ecrans.OrderBy(e => (e.X, e.Y) != (0, 0)).ThenBy(e => e.X).ThenBy(e => e.Y).Select(e => e.Ecran)];
        return Ecrans.Count > 0;
    }

    private static (int, int) Paire(Dictionary<string, VariantValue> details, string nom) =>
        details.TryGetValue(nom, out var v) ? (v.GetItem(0).GetInt32(), v.GetItem(1).GetInt32()) : (0, 0);

    /// <summary>Accès au serveur d'images PipeWire, limité aux écrans partagés.</summary>
    public Task<SafeFileHandle> OuvrirImages()
    {
        using var e = _bus.GetMessageWriter();
        e.WriteMethodCallHeader(Service, Objet, Partage, "OpenPipeWireRemote", "oa{sv}", MessageFlags.None);
        e.WriteObjectPath(_session);
        e.WriteDictionary(new Dictionary<string, VariantValue>());
        return _bus.CallMethodAsync(e.CreateMessage(), static (Message m, object? _) => m.GetBodyReader().ReadHandle<SafeFileHandle>()!, null);
    }

    public void Deplacer(EcranPartage ecran, double x, double y)
    {
        using var e = Notifier("NotifyPointerMotionAbsolute", "oa{sv}udd");
        e.WriteUInt32(ecran.Numero);
        e.WriteDouble(x);
        e.WriteDouble(y);
        Envoyer(e);
    }

    public void Bouton(int code, bool enfonce) => Notifier("NotifyPointerButton", code, enfonce ? 1u : 0u);

    /// <summary>
    /// Le bureau transmet une touche un peu après l'avoir reçue, mais Maj ou Ctrl tout de suite : relâchées trop vite,
    /// elles ne compteraient plus. Un relâchement attend donc, comme avec un vrai doigt.
    /// </summary>
    public void Touche(uint symbole, bool enfoncee)
    {
        if (enfoncee) _dernierAppui = Stopwatch.GetTimestamp();
        else if (AppuiMs - Stopwatch.GetElapsedTime(_dernierAppui).TotalMilliseconds is > 0 and var reste) Thread.Sleep((int)Math.Ceiling(reste));
        Notifier("NotifyKeyboardKeysym", (int)symbole, enfoncee ? 1u : 0u);
    }

    /// <summary>Crans positifs vers le bas.</summary>
    public void Molette(int crans)
    {
        using var e = Notifier("NotifyPointerAxisDiscrete", "oa{sv}ui");
        e.WriteUInt32(0);
        e.WriteInt32(crans);
        Envoyer(e);
    }

    private void Notifier(string methode, int code, uint etat)
    {
        using var e = Notifier(methode, "oa{sv}iu");
        e.WriteInt32(code);
        e.WriteUInt32(etat);
        Envoyer(e);
    }

    private MessageWriter Notifier(string methode, string signature)
    {
        var e = _bus.GetMessageWriter();
        e.WriteMethodCallHeader(Service, Objet, Commande, methode, signature, MessageFlags.None);
        e.WriteObjectPath(_session);
        e.WriteDictionary(new Dictionary<string, VariantValue>());
        return e;
    }

    /// <summary>
    /// Attend la réponse : le guichet traite en parallèle les demandes qui se suivent de trop près, et une touche
    /// serait relâchée avant d'être enfoncée.
    /// </summary>
    private void Envoyer(MessageWriter e)
    {
        try
        {
            _bus.CallMethodAsync(e.CreateMessage()).Wait(ReponseMs);
        }
        catch (Exception x) when (x is AggregateException or DBusExceptionBase or ObjectDisposedException)
        {
            // Le parent a arrêté le partage : la fin de la séance est annoncée par ailleurs.
        }
    }

    private Task<uint> LireVersion()
    {
        using var e = _bus.GetMessageWriter();
        e.WriteMethodCallHeader(Service, Objet, "org.freedesktop.DBus.Properties", "Get", "ss", MessageFlags.None);
        e.WriteString(Commande);
        e.WriteString("version");
        return _bus.CallMethodAsync(e.CreateMessage(), static (Message m, object? _) => m.GetBodyReader().ReadVariantValue().GetUInt32(), null);
    }

    /// <summary>Le guichet répond plus tard, par un signal. Renvoie null si le parent refuse.</summary>
    private async Task<Dictionary<string, VariantValue>?> Appeler(string service, string methode, string signature, string? session, bool fenetre,
        Dictionary<string, VariantValue> options, CancellationToken arret)
    {
        var jeton = Jeton();
        var demande = $"{Objet}/request/{_bus.UniqueName![1..].Replace('.', '_')}/{jeton}";
        var reponse = new TaskCompletionSource<(uint Code, Dictionary<string, VariantValue> Resultats)>(TaskCreationOptions.RunContinuationsAsynchronously);
        using var suivi = await _bus.WatchSignalAsync(Service, demande, "org.freedesktop.portal.Request", "Response",
            static (Message m, object? _) =>
            {
                var r = m.GetBodyReader();
                return (r.ReadUInt32(), r.ReadDictionaryOfStringToVariantValue());
            },
            (Notification<(uint, Dictionary<string, VariantValue>)> recu) =>
            {
                if (recu.HasValue) reponse.TrySetResult(recu.Value);
                else reponse.TrySetException(new IOException("Bureau injoignable"));
            }, ObserverFlags.EmitOnConnectionClosed, false, null);
        options["handle_token"] = jeton;
        await _bus.CallMethodAsync(Preparer());
        var (code, resultats) = await reponse.Task.WaitAsync(arret);
        return code == 0 ? resultats : null;

        MessageBuffer Preparer()
        {
            using var e = _bus.GetMessageWriter();
            e.WriteMethodCallHeader(Service, Objet, service, methode, signature, MessageFlags.None);
            if (session is not null) e.WriteObjectPath(session);
            if (fenetre) e.WriteString("");
            e.WriteDictionary(options);
            return e.CreateMessage();
        }
    }

    private static string Jeton() => "depano" + Guid.NewGuid().ToString("N");

    private static string? LireAccord(string fichier)
    {
        try
        {
            return File.ReadAllText(fichier) is { Length: > 0 and < 200 } accord ? accord : null;
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            return null;
        }
    }

    private static void EcrireAccord(string fichier, string accord)
    {
        try
        {
            Directory.CreateDirectory(Path.GetDirectoryName(fichier)!);
            File.WriteAllText(fichier, accord);
            if (OperatingSystem.IsLinux()) File.SetUnixFileMode(fichier, UnixFileMode.UserRead | UnixFileMode.UserWrite);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            // L'accord sera redemandé la fois suivante.
        }
    }

    /// <summary>Le bureau arrête le partage dès que la connexion se ferme.</summary>
    public void Dispose()
    {
        _bus.Dispose();
        _fermee.TrySetResult();
    }
}
