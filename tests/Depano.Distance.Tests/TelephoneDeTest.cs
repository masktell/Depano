using System.Collections.Concurrent;
using System.Text;
using Depano.Seance;
using SIPSorcery.Net;
using SIPSorceryMedia.Abstractions;

namespace Depano.Distance.Tests;

/// <summary>Joue le téléphone : un second pair WebRTC par offre reçue.</summary>
internal sealed class TelephoneDeTest : IAsyncDisposable
{
    private readonly ILiaisonPair _liaison;
    private readonly Func<string, string> _modifierReponse;
    private readonly CancellationTokenSource _arret = new();
    private volatile Connexion? _connexion;
    private Secours? _secours;
    private TunnelSecours? _tunnel;

    public TelephoneDeTest(ILiaisonPair liaison, Func<string, string>? modifierReponse = null)
    {
        (_liaison, _modifierReponse) = (liaison, modifierReponse ?? (sdp => sdp));
        _ = Negocier();
    }

    private sealed record Connexion(int Numero, RTCPeerConnection Pair, TaskCompletionSource<RTCDataChannel> Canal);

    public ConcurrentQueue<byte[]> Images { get; } = new();
    public ConcurrentQueue<string> Messages { get; } = new();
    public ConcurrentQueue<int> Offres { get; } = new();
    public string Offre { get; private set; } = "";
    public bool FinRecue { get; private set; }

    /// <summary>Passe par le serveur sans attendre l'échec de la liaison directe.</summary>
    public bool SecoursImmediat { get; set; }

    /// <summary>Reçoit les offres sans y répondre.</summary>
    public bool Sourd { get; set; }

    public async Task Agir(params string[] actions)
    {
        await Attente.Que(() => _connexion is not null);
        var canal = await _connexion!.Canal.Task.WaitAsync(TimeSpan.FromSeconds(15));
        await Attente.Que(() => canal.readyState == RTCDataChannelState.open);
        foreach (var action in actions) canal.send(action);
    }

    public Task Terminer() => _liaison.Envoyer(new Fin(), default);
    public Task Envoyer(MessageRecu message) => _liaison.Envoyer(message, default);

    public void DemanderImageCle() => _connexion!.Pair.SendRtcpFeedback(SDPMediaTypesEnum.video,
        new RTCPFeedback(_connexion.Pair.VideoLocalTrack.Ssrc, _connexion.Pair.VideoRemoteTrack.Ssrc, PSFBFeedbackTypesEnum.PLI));

    /// <summary>Coupe le réseau sans prévenir.</summary>
    public void Disparaitre() => _connexion!.Pair.GetRtpChannel().Close("essai");

    public async ValueTask DisposeAsync()
    {
        await _arret.CancelAsync();
        _connexion?.Pair.Dispose();
        if (_tunnel is not null) await _tunnel.DisposeAsync();
    }

    private Connexion Creer(int numero)
    {
        var pair = new RTCPeerConnection(new RTCConfiguration());
        var ouverture = new TaskCompletionSource<RTCDataChannel>(TaskCreationOptions.RunContinuationsAsynchronously);
        pair.addTrack(new MediaStreamTrack(new VideoFormat(VideoCodecsEnum.H264, 102, 90000,
            "level-asymmetry-allowed=1;packetization-mode=1;profile-level-id=42e01f"), MediaStreamStatusEnum.RecvOnly));
        pair.OnVideoFrameReceived += (_, _, image, _) => Images.Enqueue(image);
        pair.ondatachannel += canal =>
        {
            canal.onmessage += (_, _, donnees) => Messages.Enqueue(Encoding.UTF8.GetString(donnees));
            ouverture.TrySetResult(canal);
        };
        pair.onicecandidate += c => _ = _liaison.Envoyer(
            new Candidat(c.candidate, c.sdpMid, c.sdpMLineIndex, numero), default);
        return new Connexion(numero, pair, ouverture);
    }

    private async Task Secourir(RTCPeerConnection pair)
    {
        if (_tunnel is not null) await _tunnel.DisposeAsync();
        _tunnel = new TunnelSecours(_secours!);
        await _tunnel.Pret;
        pair.addIceCandidate(new RTCIceCandidateInit { candidate = _tunnel.Candidat, sdpMid = "0" });
    }

    private async Task Negocier()
    {
        while (await _liaison.Recevoir(_arret.Token) is { } message)
        {
            switch (message)
            {
                case Relais r:
                    _secours = r.Secours;
                    break;
                case Offre o:
                    Offre = o.Sdp;
                    Offres.Enqueue(o.Numero);
                    if (Sourd) break;
                    _connexion?.Pair.Dispose();
                    var connexion = Creer(o.Numero);
                    connexion.Pair.setRemoteDescription(new RTCSessionDescriptionInit { type = RTCSdpType.offer, sdp = o.Sdp });
                    var reponse = connexion.Pair.createAnswer();
                    await connexion.Pair.setLocalDescription(reponse);
                    _connexion = connexion;
                    await _liaison.Envoyer(new Reponse(_modifierReponse(reponse.sdp), o.Numero), default);
                    if (SecoursImmediat) await Secourir(connexion.Pair);
                    break;
                case Candidat c when c.Numero == _connexion?.Numero:
                    _connexion.Pair.addIceCandidate(new RTCIceCandidateInit
                    {
                        candidate = c.Texte, sdpMid = c.Mid, sdpMLineIndex = (ushort)c.Index,
                    });
                    break;
                case Fin:
                    FinRecue = true;
                    break;
            }
        }
    }
}

internal static class Attente
{
    public static async Task Que(Func<bool> condition, int secondes = 15)
    {
        for (var limite = DateTime.UtcNow.AddSeconds(secondes); !condition(); await Task.Delay(10))
            if (DateTime.UtcNow > limite) throw new TimeoutException("Condition non remplie");
    }
}
