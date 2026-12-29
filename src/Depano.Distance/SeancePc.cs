using System.Collections.Concurrent;
using System.Diagnostics;
using System.Text;
using System.Text.Json.Nodes;
using Depano.Seance;
using Depano.Windows.Bureau;
using Depano.Windows.Capture;
using Depano.Windows.Entrees;
using Depano.Windows.Reseau;
using Depano.Windows.Video;
using SIPSorcery.Net;
using SIPSorceryMedia.Abstractions;

namespace Depano.Distance;

/// <summary><c>Cedee</c> : un autre programme poursuit la séance.</summary>
public enum FinSeance { ArreteeParLeTelephone, ArreteeSurLePc, ConnexionPerdue, ConnexionImpossible, Cedee }

/// <summary>Droits de Dépano sur le PC. <c>Refuse</c> et <c>Echec</c> : la séance continue sans.</summary>
public enum Droits { Normal, Demande, Refuse, Echec, Admin }

/// <summary><c>Relayee</c> est null tant que la connexion n'est pas établie.</summary>
public sealed record EtatSeance(string Encodeur, int Debit, int ImagesParSeconde, double Echelle, bool? Relayee);

/// <summary>
/// Une connexion WebRTC de la séance, côté PC : envoie l'écran au téléphone vérifié et exécute ses
/// actions. Un objet sert à une seule connexion.
/// </summary>
internal sealed class SeancePc
{
    private static readonly TimeSpan AttenteRelais = TimeSpan.FromSeconds(6);
    private static readonly TimeSpan AttenteConnexion = TimeSpan.FromSeconds(18);
    // La liaison directe est toujours essayée d'abord : elle est plus rapide et ne coûte rien au serveur.
    private static readonly TimeSpan AttenteDirecte = TimeSpan.FromSeconds(4);
    // L'image est figée : la liaison directe, qui répond en une seconde, a moins de temps.
    private static readonly TimeSpan AttenteDirecteReprise = TimeSpan.FromSeconds(2);
    // Relié, le téléphone donne signe de vie au moins toutes les 3 secondes.
    private static readonly TimeSpan SilenceMaximum = TimeSpan.FromSeconds(5);
    // Le réseau revenu, SIPSorcery peut mettre deux vérifications de 3 secondes à le constater.
    private static readonly TimeSpan AttenteRetour = TimeSpan.FromSeconds(7);

    private readonly ILiaisonPair _liaison;
    private readonly ISortie _sortie;
    private readonly FluxVideo _video;
    private readonly MesurePertes _pertes = new();
    private readonly Fraicheur _fraicheur = new();
    private readonly Stopwatch _horloge = Stopwatch.StartNew();
    private readonly Lock _verrouEcran = new();
    private readonly BlockingCollection<ActionDistante> _actions = [];
    private readonly TaskCompletionSource<Relais> _relais = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private readonly TaskCompletionSource _connexion = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private readonly TaskCompletionSource<FinSeance> _fin = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private readonly TaskCompletionSource _repondue = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private long _dernierSigne;
    private RTCPeerConnection? _pair;
    private RTCDataChannel? _canal;
    private bool _reponseRecue;
    private EcranAffiche? _ecran;
    // Écran demandé, pas encore affiché : les positions reçues visent l'ancien.
    private int? _attendu;
    private bool _attente;

    public SeancePc(ILiaisonPair liaison, Func<ICaptureEcran> capture, ISortie sortie)
    {
        (_liaison, _sortie) = (liaison, sortie);
        _video = new FluxVideo(capture, (instant, image) => _pair!.SendVideoAt(instant, image), Annoncer, Attendre);
    }

    /// <summary>Distingue cette connexion des précédentes dans la négociation.</summary>
    public int Numero { get; init; } = 1;

    /// <summary>Terminée quand la connexion est établie.</summary>
    public Task Etablie => _connexion.Task;

    /// <summary>Écran affiché, à partir de 1.</summary>
    public int Ecran
    {
        get { lock (_verrouEcran) return _ecran?.Numero ?? _ecranInitial; }
        init => _video.Choisir(_ecranInitial = value);
    }
    private readonly int _ecranInitial = 1;

    public Func<Droits> Droits { get; init; } = () => default;

    /// <summary>N'utilise que le passage par le serveur, pour l'essayer.</summary>
    public bool RelaisImpose { get; init; }

    public EtatSeance Etat
    {
        get
        {
            var (debit, cadence, echelle) = _video.Reglage;
            var trajet = (_pair?.GetRtpChannel() as RtpIceChannel)?.NominatedEntry;
            bool? relayee = trajet is null ? null
                : trajet.LocalCandidate.type == RTCIceCandidateType.relay || trajet.RemoteCandidate.type == RTCIceCandidateType.relay;
            return new EtatSeance(_video.Encodeur, debit, cadence, echelle, relayee);
        }
    }

    public async Task<FinSeance> Executer(CancellationToken arret)
    {
        using var travail = new CancellationTokenSource();
        await using var demande = arret.Register(() => _fin.TrySetResult(FinSeance.ArreteeSurLePc));
        var reception = Recevoir(travail.Token);
        Task[] fils = [];
        var secours = Task.CompletedTask;
        try
        {
            await Task.WhenAny(_relais.Task, _fin.Task, Task.Delay(AttenteRelais, travail.Token));
            if (!_fin.Task.IsCompleted)
            {
                var relais = _relais.Task.IsCompletedSuccessfully ? _relais.Task.Result : new Relais([]);
                await Proposer(relais.Serveurs);
                if (relais.Secours is not null) secours = Secourir(relais.Secours, travail.Token);
                await Task.WhenAny(_connexion.Task, _fin.Task, Task.Delay(AttenteConnexion, travail.Token));
                _ = Surveiller(travail.Token);
                if (_connexion.Task.IsCompleted) fils = [Lancer(_video.Executer, travail.Token), Lancer(Agir, travail.Token)];
                else _fin.TrySetResult(FinSeance.ConnexionImpossible);
            }
            return await _fin.Task;
        }
        finally
        {
            await travail.CancelAsync();
            await Task.WhenAll(fils);
            await reception;
            _pair?.Dispose();
            await secours;
        }
    }

    /// <summary>Sans liaison directe, passe par le serveur jusqu'à la fin de la connexion. L'autre appareil fait de même.</summary>
    private async Task Secourir(Secours secours, CancellationToken arret)
    {
        try
        {
            if (!RelaisImpose) await Task.WhenAny(_connexion.Task, Task.Delay(Numero > 1 ? AttenteDirecteReprise : AttenteDirecte, arret));
            if (_connexion.Task.IsCompleted) return;
            await using var tunnel = new TunnelSecours(secours);
            await Task.WhenAll(tunnel.Pret, _repondue.Task).WaitAsync(arret);
            if (_connexion.Task.IsCompleted) return;
            Essayer(() => { _pair!.addIceCandidate(new RTCIceCandidateInit { candidate = tunnel.Candidat, sdpMid = "0" }); return true; });
            await Task.Delay(Timeout.Infinite, arret);
        }
        catch (Exception e) when (e is OperationCanceledException or System.Net.Sockets.SocketException)
        {
        }
    }

    /// <summary>Une erreur imprévue sur l'un des fils termine la séance.</summary>
    private Task Lancer(Action<CancellationToken> action, CancellationToken arret) => Task.Factory.StartNew(() =>
    {
        try
        {
            action(arret);
        }
        catch (Exception e)
        {
            _fin.TrySetException(e);
        }
    }, CancellationToken.None, TaskCreationOptions.LongRunning, TaskScheduler.Default);

    private async Task Proposer(IReadOnlyList<ServeurIce> serveurs)
    {
        var pair = _pair = new RTCPeerConnection(new RTCConfiguration
        {
            X_UseRtpFeedbackProfile = true,
            iceServers = [.. serveurs.SelectMany(s => s.Urls.Select(url => new RTCIceServer
            {
                urls = url, username = s.Utilisateur, credential = s.MotDePasse,
            }))],
        });
        if (pair.GetRtpChannel() is { } canal)
        {
            RouteDirecte.Attacher(canal.RtpSocket);
            canal.OnStunMessageReceived += (_, _, _) => SigneDeVie();
        }
        pair.addTrack(new MediaStreamTrack(new VideoFormat(VideoCodecsEnum.H264, 102, 90_000,
            "level-asymmetry-allowed=1;packetization-mode=1;profile-level-id=42e01f"), MediaStreamStatusEnum.SendOnly));
        pair.OnKeyFrameRequested += _ => _video.DemanderImageCle();
        pair.OnReceiveReport += LireRapport;
        pair.onconnectionstatechange += SuivreConnexion;
        _canal = await pair.createDataChannel("actions");
        _canal.onopen += () =>
        {
            EnvoyerEcran();
            AnnoncerDroits();
            lock (_verrouEcran) if (_attente) EnvoyerAttente();
        };
        _canal.onmessage += (_, _, donnees) =>
        {
            if (ActionDistante.Lire(Encoding.UTF8.GetString(donnees), out var action)
                && _fraicheur.Accepter(action!, _horloge.Elapsed)) _actions.Add(action!);
        };

        // L'offre part avant les adresses trouvées pendant sa préparation.
        var offreEnvoyee = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        pair.onicecandidate += c => _ = EnvoyerCandidat(c, offreEnvoyee.Task);
        var offre = pair.createOffer();
        await pair.setLocalDescription(offre);
        await Envoyer(new Offre(Completable(offre.sdp), Numero));
        offreEnvoyee.SetResult();
    }

    /// <summary>Retire la fin annoncée des adresses : celle du secours peut arriver plus tard.</summary>
    private string Completable(string sdp) => string.Join("\r\n", sdp.Split("\r\n").Where(l =>
        !l.StartsWith("a=end-of-candidates", StringComparison.Ordinal)
        && !(RelaisImpose && l.StartsWith("a=candidate", StringComparison.Ordinal))));

    private async Task EnvoyerCandidat(RTCIceCandidate? c, Task offreEnvoyee)
    {
        if (c is null || RelaisImpose) return;
        await offreEnvoyee;
        await Envoyer(new Candidat(c.candidate, c.sdpMid, c.sdpMLineIndex, Numero));
    }

    /// <summary>Une liaison perdue avec le serveur n'arrête pas une séance déjà établie.</summary>
    private async Task Envoyer(MessageRecu message)
    {
        try
        {
            await _liaison.Envoyer(message, CancellationToken.None);
        }
        catch (IOException)
        {
        }
    }

    private async Task Recevoir(CancellationToken arret)
    {
        try
        {
            while (await _liaison.Recevoir(arret) is { } message) Traiter(message);
            // Le serveur n'est plus utile une fois les deux appareils reliés.
            if (!_connexion.Task.IsCompleted) _fin.TrySetResult(FinSeance.ConnexionPerdue);
        }
        catch (OperationCanceledException)
        {
        }
    }

    private void Traiter(MessageRecu message)
    {
        switch (message)
        {
            case Relais r:
                _relais.TrySetResult(r);
                break;
            case Fin:
                _fin.TrySetResult(FinSeance.ArreteeParLeTelephone);
                break;
            // Une offre envoyée juste avant une coupure du serveur a pu se perdre.
            case Retablie when !_connexion.Task.IsCompleted:
            case Reprendre r when r.Numero == Numero:
                _fin.TrySetResult(FinSeance.ConnexionPerdue);
                break;
            case Reponse r when r.Numero == Numero && _pair is not null && !_reponseRecue:
                _reponseRecue = true;
                if (!Essayer(() => _pair.setRemoteDescription(new RTCSessionDescriptionInit
                    {
                        type = RTCSdpType.answer, sdp = Completable(r.Sdp),
                    }) == SetDescriptionResultEnum.OK))
                    _fin.TrySetResult(FinSeance.ConnexionImpossible);
                else _repondue.TrySetResult();
                break;
            case Candidat c when !RelaisImpose && c.Numero == Numero && _reponseRecue && c.Index is >= 0 and <= ushort.MaxValue:
                Essayer(() =>
                {
                    _pair!.addIceCandidate(new RTCIceCandidateInit
                    {
                        candidate = c.Texte, sdpMid = c.Mid, sdpMLineIndex = (ushort)c.Index,
                    });
                    return true;
                });
                break;
        }
    }

    /// <summary>La bibliothèque signale un texte illisible par des exceptions de types variés.</summary>
    private static bool Essayer(Func<bool> action)
    {
        try
        {
            return action();
        }
        catch (Exception)
        {
            return false;
        }
    }

    private void SuivreConnexion(RTCPeerConnectionState etat)
    {
        switch (etat)
        {
            case RTCPeerConnectionState.connected:
                _connexion.TrySetResult();
                break;
            case RTCPeerConnectionState.disconnected:
                _ = AttendreRetour();
                break;
            case RTCPeerConnectionState.failed or RTCPeerConnectionState.closed:
                _fin.TrySetResult(_connexion.Task.IsCompleted ? FinSeance.ConnexionPerdue : FinSeance.ConnexionImpossible);
                break;
        }
    }

    private async Task AttendreRetour()
    {
        await Task.WhenAny(_fin.Task, Task.Delay(AttenteRetour));
        if (_pair!.connectionState != RTCPeerConnectionState.connected) _fin.TrySetResult(FinSeance.ConnexionPerdue);
    }

    private void SigneDeVie() => Volatile.Write(ref _dernierSigne, Stopwatch.GetTimestamp());

    /// <summary>Un VPN activé pendant la séance peut tout bloquer sans que WebRTC le voie avant longtemps.</summary>
    private async Task Surveiller(CancellationToken arret)
    {
        SigneDeVie();
        while (Stopwatch.GetElapsedTime(Volatile.Read(ref _dernierSigne)) < SilenceMaximum)
        {
            await Task.Delay(500, arret).ConfigureAwait(ConfigureAwaitOptions.SuppressThrowing);
            if (arret.IsCancellationRequested) return;
        }
        _fin.TrySetResult(FinSeance.ConnexionPerdue);
    }

    private void LireRapport(System.Net.IPEndPoint adresse, SDPMediaTypesEnum media, RTCPCompoundPacket rapport)
    {
        SigneDeVie();
        if (media != SDPMediaTypesEnum.video) return;
        var mesures = rapport.ReceiverReport?.ReceptionReports ?? rapport.SenderReport?.ReceptionReports;
        var allerRetour = _pair!.VideoRtcpSession.RoundTripTime;
        if (mesures is not [var mesure, ..] || allerRetour <= TimeSpan.Zero) return;
        // Le total des pertes est un nombre signé de 24 bits.
        var perdus = mesure.PacketsLost << 8 >> 8;
        if (_pertes.Ajouter(mesure.ExtendedHighestSequenceNumber, perdus, _horloge.Elapsed) is { } taux)
            _video.Rapport(taux, allerRetour);
    }

    private void Annoncer(EcranAffiche ecran)
    {
        lock (_verrouEcran)
        {
            _ecran = ecran;
            if (_attendu == ecran.Numero || _attendu > ecran.Total) _attendu = null;
        }
        EnvoyerEcran();
    }

    private void EnvoyerEcran()
    {
        lock (_verrouEcran)
        {
            if (_ecran is null) return;
            EnvoyerSurCanal(new JsonObject
            {
                ["t"] = "ecran", ["l"] = _ecran.Zone.Largeur, ["h"] = _ecran.Zone.Hauteur,
                ["n"] = _ecran.Numero, ["total"] = _ecran.Total,
            });
        }
    }

    public void AnnoncerDroits() => EnvoyerSurCanal(new JsonObject { ["t"] = "droits", ["e"] = Droits().ToString().ToLowerInvariant() });

    /// <summary>Windows cache l'écran tant qu'il attend une réponse du parent.</summary>
    private void Attendre(bool attente)
    {
        lock (_verrouEcran)
        {
            _attente = attente;
            EnvoyerAttente();
        }
    }

    private void EnvoyerAttente() => EnvoyerSurCanal(new JsonObject { ["t"] = "attente", ["b"] = _attente });

    /// <summary>Sans effet avant l'ouverture du canal.</summary>
    private void EnvoyerSurCanal(JsonObject message)
    {
        if (_canal is not { readyState: RTCDataChannelState.open } canal) return;
        Essayer(() => { canal.send(message.ToJsonString()); return true; });
    }

    /// <summary>Renvoie false pour un clic ou un déplacement qui vise un écran qui n'est plus affiché.</summary>
    private bool Situer(ActionDistante action, Injecteur injecteur)
    {
        lock (_verrouEcran)
        {
            if (_attendu is not null && action is Deplacer or Bouton { Enfonce: true }) return false;
            if (_ecran is not null) injecteur.Origine = (_ecran.Zone.X, _ecran.Zone.Y);
            return true;
        }
    }

    private void Choisir(int numero, Injecteur injecteur)
    {
        lock (_verrouEcran)
        {
            if (_ecran is null || numero < 1 || numero > _ecran.Total || numero == (_attendu ?? _ecran.Numero)) return;
            _attendu = numero;
        }
        injecteur.ToutRelacher();
        _video.Choisir(numero);
    }

    private void Agir(CancellationToken arret)
    {
        using var bureau = new BureauActif();
        bureau.Suivre();
        var injecteur = new Injecteur(_sortie);
        try
        {
            foreach (var action in _actions.GetConsumingEnumerable(arret))
            {
                if (arret.IsCancellationRequested) break;
                bureau.Suivre();
                if (action is Choisir choix) Choisir(choix.Numero, injecteur);
                else if (Situer(action, injecteur)) injecteur.Executer(action, arret);
            }
        }
        catch (OperationCanceledException)
        {
        }
        finally
        {
            injecteur.ToutRelacher();
        }
    }
}
