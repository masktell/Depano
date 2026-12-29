using System.Threading.Channels;
using Depano.Seance;
using Depano.Windows.Capture;
using Depano.Windows.Entrees;

namespace Depano.Distance;

/// <summary>
/// Point de départ d'une séance. <c>Reprise</c> : le téléphone a déjà été relié, il reste 60 secondes
/// pour le retrouver.
/// </summary>
public sealed record Depart(int Numero = 1, int Ecran = 1, bool Reprise = false);

/// <summary>
/// Séance côté PC, du premier envoi de l'écran jusqu'à son arrêt par l'un des deux. Une connexion
/// perdue est remplacée par une nouvelle pendant 60 secondes. Un objet sert à une seule séance.
/// </summary>
public sealed class SeanceReprenable(ILiaisonPair liaison, Func<ICaptureEcran> capture, ISortie sortie, TimeProvider horloge)
{
    private static readonly TimeSpan DureeReprise = TimeSpan.FromSeconds(60);
    private static readonly TimeSpan AttenteEnvoiFin = TimeSpan.FromSeconds(2);

    private readonly TaskCompletionSource<FinSeance> _fin = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private readonly SemaphoreSlim _retablie = new(0);
    private volatile Voie _voie = new(liaison);
    private volatile SeancePc? _connexion;
    private readonly TaskCompletionSource<Depart?> _suite = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private volatile bool _telephoneParti;
    private volatile Droits _droits;

    /// <summary>Vrai au début d'une coupure, faux quand l'image revient.</summary>
    public event Action<bool>? Coupure;

    /// <summary>N'utilise que le passage par le serveur, pour l'essayer.</summary>
    public bool RelaisImpose { get; init; }

    public Depart Depart { get; init; } = new();

    /// <summary>Annoncés au téléphone à chaque connexion et à chaque changement.</summary>
    public Droits Droits
    {
        get => _droits;
        set
        {
            _droits = value;
            _connexion?.AnnoncerDroits();
        }
    }

    /// <summary>Faux si le serveur ne permet plus de proposer une nouvelle connexion.</summary>
    public bool PeutReprendre => !_perdue;

    public EtatSeance? Etat => _connexion?.Etat;

    public async Task<FinSeance> Executer(CancellationToken arret)
    {
        // Annuler une lecture ferme la liaison : elle n'a lieu qu'après l'envoi du message de fin.
        using var lecture = new CancellationTokenSource();
        await using var demande = arret.Register(() => _fin.TrySetResult(FinSeance.ArreteeSurLePc));
        var reception = Distribuer(lecture.Token);
        var fin = FinSeance.ConnexionPerdue;
        try
        {
            fin = await Enchainer();
        }
        finally
        {
            if (fin is not (FinSeance.ArreteeParLeTelephone or FinSeance.Cedee)) await PrevenirTelephone();
            await lecture.CancelAsync();
            await reception;
            if (fin == FinSeance.Cedee && _telephoneParti) fin = FinSeance.ArreteeParLeTelephone;
            _suite.TrySetResult(fin == FinSeance.Cedee ? new Depart(_connexion!.Numero + 1, _connexion.Ecran, Reprise: true) : null);
        }
        return fin;
    }

    /// <summary>
    /// Arrête la connexion sans prévenir le téléphone ni fermer la liaison, pour qu'un autre programme
    /// poursuive la séance. Renvoie null si elle est déjà finie.
    /// </summary>
    public Task<Depart?> Ceder()
    {
        _fin.TrySetResult(FinSeance.Cedee);
        return _suite.Task;
    }

    private async Task<FinSeance> Enchainer()
    {
        var dejaEtablie = Depart.Reprise;
        var ecran = Depart.Ecran;
        var limite = Depart.Reprise ? new CancellationTokenSource(DureeReprise, horloge) : null;
        try
        {
            if (limite is not null && !await Preparer(limite.Token)) return Perdue();
            for (var numero = Depart.Numero; ; numero++)
            {
                var connexion = _connexion = new SeancePc(_voie, capture, sortie) 
                {
                    Numero = numero, Ecran = ecran, RelaisImpose = RelaisImpose, Droits = () => _droits,
                };
                using var arretConnexion = new CancellationTokenSource();
                var execution = connexion.Executer(arretConnexion.Token);
                var abandon = Quand(limite);
                await Task.WhenAny(execution, _fin.Task, connexion.Etablie, abandon);
                if (connexion.Etablie.IsCompleted && !_fin.Task.IsCompleted)
                {
                    dejaEtablie = true;
                    if (limite is not null) Coupure?.Invoke(false);
                    limite?.Dispose();
                    limite = null;
                    await Task.WhenAny(execution, _fin.Task);
                }
                await arretConnexion.CancelAsync();
                var fin = await execution;
                ecran = connexion.Ecran;

                if (_fin.Task.IsCompleted) return await _fin.Task;
                if (fin == FinSeance.ArreteeParLeTelephone) return fin;
                if (!dejaEtablie && fin == FinSeance.ConnexionImpossible) return fin;
                if (limite is null)
                {
                    limite = new CancellationTokenSource(DureeReprise, horloge);
                    if (dejaEtablie) Coupure?.Invoke(true);
                }
                if (!await Preparer(limite.Token)) return Perdue();
            }
        }
        finally
        {
            limite?.Dispose();
        }
    }

    private FinSeance Perdue() => _fin.Task.IsCompleted ? _fin.Task.Result : FinSeance.ConnexionPerdue;

    /// <summary>Attend de pouvoir négocier une nouvelle connexion. Renvoie false si la séance est perdue.</summary>
    private async Task<bool> Preparer(CancellationToken limite)
    {
        while (!limite.IsCancellationRequested && !_fin.Task.IsCompleted && !_voie.Fermee)
        {
            var voie = new Voie(liaison);
            _voie = voie;
            if (_perdue) voie.Fermer();
            while (_retablie.Wait(0)) { }
            try
            {
                await voie.Envoyer(new DemanderRelais(), CancellationToken.None);
                return true;
            }
            catch (IOException)
            {
                // Le retour de la liaison, sa perte ou la fin de la séance.
                await Task.WhenAny(_retablie.WaitAsync(limite), _fin.Task);
            }
        }
        return false;
    }

    private volatile bool _perdue;

    private async Task Distribuer(CancellationToken arret)
    {
        try
        {
            while (await liaison.Recevoir(arret) is { } message)
            {
                if (message is Fin)
                {
                    _telephoneParti = true;
                    _fin.TrySetResult(FinSeance.ArreteeParLeTelephone);
                }
                _voie.Donner(message);
                if (message is Retablie) _retablie.Release();
            }
        }
        catch (OperationCanceledException)
        {
            return;
        }
        // Une séance établie continue sans le serveur, mais ne pourra plus reprendre.
        _perdue = true;
        _voie.Fermer();
        _retablie.Release();
    }

    private async Task PrevenirTelephone()
    {
        try
        {
            using var limite = new CancellationTokenSource(AttenteEnvoiFin);
            await liaison.Envoyer(new Fin(), limite.Token);
        }
        catch (Exception e) when (e is IOException or OperationCanceledException)
        {
        }
    }

    private static Task Quand(CancellationTokenSource? limite)
    {
        if (limite is null) return Task.Delay(Timeout.Infinite);
        var atteinte = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        limite.Token.Register(() => atteinte.TrySetResult());
        return atteinte.Task;
    }

    /// <summary>Part de la liaison réservée à une connexion : ce qui arrive ensuite va à la suivante.</summary>
    private sealed class Voie(ILiaisonPair liaison) : ILiaisonPair
    {
        private readonly Channel<MessageRecu> _recus = Channel.CreateUnbounded<MessageRecu>();

        public bool Fermee { get; private set; }

        public void Donner(MessageRecu message) => _recus.Writer.TryWrite(message);

        public void Fermer()
        {
            Fermee = true;
            _recus.Writer.TryComplete();
        }

        public Task Envoyer(MessageRecu message, CancellationToken arret) => liaison.Envoyer(message, arret);

        public async Task<MessageRecu?> Recevoir(CancellationToken arret) =>
            await _recus.Reader.WaitToReadAsync(arret) ? await _recus.Reader.ReadAsync(arret) : null;

        public ValueTask DisposeAsync() => ValueTask.CompletedTask;
    }
}
