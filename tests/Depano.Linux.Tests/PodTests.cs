using System.Buffers.Binary;
using Depano.Linux.Wayland;

namespace Depano.Linux.Tests;

public class PodTests
{
    private static uint Mot(byte[] pod, int numero) => BinaryPrimitives.ReadUInt32LittleEndian(pod.AsSpan(numero * 4));

    [Fact]
    public void Memoire_au_format_de_PipeWire()
    {
        // Objet, clé 6 (types de tampon), choix « drapeaux » d'un entier de 4 octets.
        uint[] attendu = [48, 15, 0x40004, 5, 6, 0, 20, 19, 4, 0, 4, 4, 6, 0];
        var pod = Pod.Memoire(6);
        Assert.Equal(attendu, Enumerable.Range(0, pod.Length / 4).Select(i => Mot(pod, i)));
    }

    [Fact]
    public void Formats_alignes_et_complets()
    {
        var pod = Pod.Formats(20);
        Assert.Equal(0, pod.Length % 8);
        Assert.Equal((uint)pod.Length - 8, Mot(pod, 0));
        Assert.Equal((1920, 1080), Pod.LireTaille(pod));
    }

    [Fact]
    public void Taille_lue_dans_un_format_choisi()
    {
        uint[] mots = [48, 15, 0x40003, 4, 1, 0, 4, 3, 2, 0, 0x20003, 0, 8, 10, 1366, 768];
        var pod = mots.SelectMany(BitConverter.GetBytes).ToArray();
        BinaryPrimitives.WriteUInt32LittleEndian(pod, (uint)pod.Length - 8);
        Assert.Equal((1366, 768), Pod.LireTaille(pod));
        Assert.Null(Pod.LireTaille(pod.AsSpan(0, 40)));
        Assert.Null(Pod.LireTaille(new byte[4]));
    }
}
