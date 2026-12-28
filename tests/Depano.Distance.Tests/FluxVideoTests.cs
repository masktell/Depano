using System.Collections.Concurrent;
using System.Runtime.InteropServices;

namespace Depano.Distance.Tests;

public class FluxVideoTests
{
    [Fact]
    public async Task Image_fixe_en_pleine_resolution()
    {
        var images = new ConcurrentQueue<byte[]>();
        var flux = new FluxVideo(() => new EcranFictif(), (_, image) => images.Enqueue(image), _ => { }, _ => { });
        for (var i = 0; i < 12; i++) flux.Rapport(0.5, TimeSpan.FromMilliseconds(50));
        Assert.Equal((300_000, 5, 0.5), flux.Reglage);

        using var arret = new CancellationTokenSource();
        var fil = Task.Factory.StartNew(() => flux.Executer(arret.Token), TaskCreationOptions.LongRunning);
        await Attente.Que(() => images.Where(EssaiSeance.EstImageCle).Select(EssaiSeance.Taille).Contains((640, 480)), 8);
        Assert.Equal((320, 240), EssaiSeance.Taille(images.First()));
        await arret.CancelAsync();
        await fil;
    }

    [Fact]
    public async Task Pc_maintenu_eveille()
    {
        const uint Continu = 0x80000000, Systeme = 1, Affichage = 2;
        uint pendant = 0, apres = 0;
        using var arret = new CancellationTokenSource();
        await Task.Factory.StartNew(() =>
        {
            new FluxVideo(() => new EcranFictif(), (_, _) =>
            {
                pendant = SetThreadExecutionState(0);
                arret.Cancel();
            }, _ => { }, _ => { }).Executer(arret.Token);
            apres = SetThreadExecutionState(0);
        }, TaskCreationOptions.LongRunning).WaitAsync(TimeSpan.FromSeconds(10));
        Assert.Equal(Continu | Systeme | Affichage, pendant);
        Assert.Equal(Continu, apres);
    }

    [Fact]
    public async Task Bureau_inaccessible()
    {
        var images = new ConcurrentQueue<byte[]>();
        var attentes = new ConcurrentQueue<bool>();
        var ecran = new EcranFictif();
        var flux = new FluxVideo(() => ecran, (_, image) => images.Enqueue(image), _ => { }, attentes.Enqueue);
        using var arret = new CancellationTokenSource();
        var fil = Task.Factory.StartNew(() => flux.Executer(arret.Token), TaskCreationOptions.LongRunning);
        await Attente.Que(() => !images.IsEmpty);
        ecran.Inaccessible = true;
        await Attente.Que(() => !attentes.IsEmpty);
        await Task.Delay(800);
        Assert.Equal([true], attentes);
        images.Clear();
        ecran.Inaccessible = false;
        await Attente.Que(() => images.Any(EssaiSeance.EstImageCle), 2);
        Assert.Equal([true, false], attentes);
        await arret.CancelAsync();
        await fil;
    }

    [DllImport("kernel32.dll")] private static extern uint SetThreadExecutionState(uint etat);
}
