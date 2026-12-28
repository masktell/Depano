using System.Text;
using Microsoft.Extensions.Logging;

/// <summary>Garde le détail de la dernière séance dans un fichier, pour comprendre un échec.</summary>
internal sealed class Journal : ILoggerFactory, ILogger
{
    private readonly StreamWriter _fichier;

    public Journal(string chemin)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(chemin)!);
        _fichier = new StreamWriter(chemin, append: false, Encoding.UTF8) { AutoFlush = true };
    }

    public void Noter(string texte)
    {
        lock (_fichier) _fichier.WriteLine($"{DateTime.Now:HH:mm:ss.fff} {texte}");
    }

    /// <summary>Affiche la ligne et la garde.</summary>
    public void Afficher(string texte)
    {
        Console.WriteLine(texte);
        Noter(texte);
    }

    public void Log<TState>(LogLevel niveau, EventId id, TState etat, Exception? erreur, Func<TState, Exception?, string> format) =>
        Noter($"[{niveau}] {format(etat, erreur)} {erreur}");

    public bool IsEnabled(LogLevel niveau) => niveau >= LogLevel.Debug;
    public IDisposable? BeginScope<TState>(TState etat) where TState : notnull => null;
    public ILogger CreateLogger(string categorie) => this;
    public void AddProvider(ILoggerProvider fournisseur) { }
    public void Dispose() => _fichier.Dispose();
}
