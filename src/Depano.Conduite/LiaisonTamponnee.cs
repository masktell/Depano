using System.Threading.Channels;
using Depano.Seance;

namespace Depano.Conduite;

/// <summary>
/// Lit sans attendre d'être lue : le départ de l'aidant se voit pendant la demande, et ce qui est
/// arrivé entre-temps reste disponible pour l'agent. Une lecture annulée ne ferme pas la liaison.
/// </summary>
internal sealed class LiaisonTamponnee : ILiaisonPair
{
    private readonly ILiaisonPair _liaison;
    private readonly Channel<MessageRecu> _recus = Channel.CreateUnbounded<MessageRecu>();
    private readonly TaskCompletionSource _partie = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private readonly Task _lecture;

    public LiaisonTamponnee(ILiaisonPair liaison)
    {
        _liaison = liaison;
        _lecture = Lire();
    }

    public Task Partie => _partie.Task;

    public Task Envoyer(MessageRecu message, CancellationToken arret) => _liaison.Envoyer(message, arret);

    public async Task<MessageRecu?> Recevoir(CancellationToken arret) =>
        await _recus.Reader.WaitToReadAsync(arret) ? await _recus.Reader.ReadAsync(arret) : null;

    private async Task Lire()
    {
        try
        {
            while (await _liaison.Recevoir(CancellationToken.None) is { } message)
            {
                _recus.Writer.TryWrite(message);
                if (message is Fin) _partie.TrySetResult();
            }
        }
        finally
        {
            _partie.TrySetResult();
            _recus.Writer.TryComplete();
        }
    }

    public async ValueTask DisposeAsync()
    {
        await _liaison.DisposeAsync();
        await _lecture.ConfigureAwait(ConfigureAwaitOptions.SuppressThrowing);
    }
}
