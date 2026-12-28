using System.Diagnostics;
using System.Runtime.InteropServices;
using Vortice.MediaFoundation;

namespace Depano.Windows.Tests.Video;

/// <summary>Décodeur H.264 de Windows : renvoie les images en NV12, telles que le téléphone les verrait.</summary>
internal sealed class DecodeurDeTest : IDisposable
{
    private static readonly Guid FaibleLatence = new("9c27891a-ed7a-40e1-88e8-b22727a024ee");
    private const int FormatChange = unchecked((int)0xC00D6D61);
    private const int EntreeRequise = unchecked((int)0xC00D6D72);
    private readonly IMFTransform _decodeur;
    private long _numero;
    private int _pas;

    public DecodeurDeTest()
    {
        MediaFactory.MFStartup().CheckError();
        var h264 = new RegisterTypeInfo { GuidMajorType = MediaTypeGuids.Video, GuidSubtype = VideoFormatGuids.H264 };
        using var decodeurs = MediaFactory.MFTEnumEx(TransformCategoryGuids.VideoDecoder,
            (uint)(EnumFlag.EnumFlagSyncmft | EnumFlag.EnumFlagSortandfilter), h264, null);
        _decodeur = decodeurs.First().ActivateObject<IMFTransform>();
        _decodeur.Attributes.Set(FaibleLatence, 1u);
        using var entree = MediaFactory.MFCreateMediaType();
        entree.Set(MediaTypeAttributeKeys.MajorType, MediaTypeGuids.Video);
        entree.Set(MediaTypeAttributeKeys.Subtype, VideoFormatGuids.H264);
        _decodeur.SetInputType(0, entree, 0);
        ChoisirSortie();
    }

    public int Largeur { get; private set; }
    public int Hauteur { get; private set; }

    /// <summary>Renvoie la luminance puis la chrominance, sans marge, ou null si aucune image ne sort.</summary>
    public byte[]? Decoder(byte[] h264)
    {
        using (var tampon = MediaFactory.MFCreateMemoryBuffer(h264.Length))
        using (var echantillon = MediaFactory.MFCreateSample())
        {
            tampon.Lock(out var p, out _, out _);
            Marshal.Copy(h264, 0, p, h264.Length);
            tampon.Unlock();
            tampon.CurrentLength = h264.Length;
            echantillon.AddBuffer(tampon);
            echantillon.SampleTime = _numero++ * 500_000;
            echantillon.SampleDuration = 500_000;
            _decodeur.ProcessInput(0, echantillon, 0);
        }
        byte[]? image = null;
        var attente = Stopwatch.StartNew();
        while (true)
        {
            using var tampon = MediaFactory.MFCreateMemoryBuffer(Math.Max(1, _decodeur.GetOutputStreamInfo(0).Size));
            using var echantillon = MediaFactory.MFCreateSample();
            echantillon.AddBuffer(tampon);
            var sortie = new OutputDataBuffer { Sample = echantillon };
            var r = _decodeur.ProcessOutput(ProcessOutputFlags.None, 1, ref sortie, out _);
            if (r.Code == EntreeRequise)
            {
                // Le décodeur travaille sur d'autres fils : son image peut arriver un peu après.
                if (image is not null || attente.ElapsedMilliseconds > 500) return image;
                Thread.Sleep(1);
                continue;
            }
            if (r.Code == FormatChange)
            {
                ChoisirSortie();
                continue;
            }
            r.CheckError();
            tampon.Lock(out var p, out _, out var taille);
            var brut = new byte[taille];
            Marshal.Copy(p, brut, 0, taille);
            tampon.Unlock();
            image = Rogner(brut);
        }
    }

    public void Dispose() => _decodeur.Dispose();

    /// <summary>Le décodeur sort des macroblocs entiers : la partie visible est indiquée à part.</summary>
    private byte[] Rogner(byte[] brut)
    {
        var hauteurCodee = brut.Length * 2 / 3 / _pas;
        var image = new byte[Largeur * Hauteur * 3 / 2];
        for (var y = 0; y < Hauteur * 3 / 2; y++)
        {
            var ligne = y < Hauteur ? y : hauteurCodee + y - Hauteur;
            brut.AsSpan(ligne * _pas, Largeur).CopyTo(image.AsSpan(y * Largeur));
        }
        return image;
    }

    private void ChoisirSortie()
    {
        for (var i = 0; ; i++)
        {
            var type = _decodeur.GetOutputAvailableType(0, i);
            if (type.GetGUID(MediaTypeAttributeKeys.Subtype) != VideoFormatGuids.NV12) continue;
            _decodeur.SetOutputType(0, type, 0);
            var taille = type.GetUInt64(MediaTypeAttributeKeys.FrameSize);
            _pas = (int)(taille >> 32);
            (Largeur, Hauteur) = ZoneVisible(type) ?? (_pas, (int)(taille & uint.MaxValue));
            return;
        }
    }

    private static (int Largeur, int Hauteur)? ZoneVisible(IMFMediaType type)
    {
        try
        {
            // MFVideoArea : deux décalages de 4 octets, puis largeur et hauteur.
            var zone = type.GetBlob(new Guid("d7388766-18fe-48c6-a177-ee894867c8c4"));
            return (BitConverter.ToInt32(zone, 8), BitConverter.ToInt32(zone, 12));
        }
        catch (SharpGen.Runtime.SharpGenException)
        {
            return null;
        }
    }
}
