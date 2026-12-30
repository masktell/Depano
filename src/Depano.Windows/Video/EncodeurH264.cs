using Depano.Commun;
using System.Diagnostics;
using System.Runtime.InteropServices;
using Depano.Windows.Capture;
using SharpGen.Runtime;
using Vortice.MediaFoundation;

namespace Depano.Windows.Video;

/// <summary>
/// Encode l'écran en H.264 par Media Foundation : une image entre, une image sort. L'encodeur
/// matériel est utilisé s'il fonctionne, sinon celui de Windows. À utiliser depuis un seul fil.
/// </summary>
public sealed class EncodeurH264 : IEncodeur
{
    /// <summary>Images par seconde sur lesquelles l'encodeur répartit le débit.</summary>
    public const int Cadence = Encodage.Cadence;

    private readonly Queue<IMFActivate> _candidats;
    private Transformation _encodeur;
    private int _debit;

    public EncodeurH264(int largeur, int hauteur, int debit, bool materiel = true)
    {
        MediaFactory.MFStartup().CheckError();
        (Largeur, Hauteur, _debit) = (largeur & ~1, hauteur & ~1, debit);
        _candidats = new Queue<IMFActivate>([.. materiel ? Lister(EnumFlag.EnumFlagHardware) : [], .. Lister(EnumFlag.EnumFlagSyncmft)]);
        _encodeur = Suivant();
    }

    /// <summary>Dimensions encodées, ramenées à des nombres pairs.</summary>
    public int Largeur { get; }
    public int Hauteur { get; }

    public string Nom => _encodeur.Nom;

    public int Debit
    {
        get => _debit;
        set
        {
            if (value == _debit) return;
            _debit = value;
            _encodeur.ChangerDebit(value);
        }
    }

    /// <summary>
    /// Renvoie l'image au format Annexe B, vide si l'encodeur l'a sautée. Une image clé se
    /// décode sans les précédentes.
    /// </summary>
    public byte[] Encoder(ImageEcran image, bool imageCle)
    {
        while (true)
        {
            try
            {
                return _encodeur.Encoder(image, imageCle);
            }
            catch (Exception e) when (e is SharpGenException or TimeoutException && _candidats.Count > 0)
            {
                _encodeur.Dispose();
                _encodeur = Suivant();
            }
        }
    }

    public void Dispose()
    {
        _encodeur.Dispose();
        foreach (var candidat in _candidats) candidat.Dispose();
        _candidats.Clear();
    }

    private Transformation Suivant()
    {
        while (_candidats.TryDequeue(out var candidat))
        {
            using (candidat)
            {
                try
                {
                    return new Transformation(candidat, Largeur, Hauteur, _debit);
                }
                catch (SharpGenException) when (_candidats.Count > 0)
                {
                }
            }
        }
        throw new NotSupportedException("Aucun encodeur H.264");
    }

    private static List<IMFActivate> Lister(EnumFlag genre)
    {
        var h264 = new RegisterTypeInfo { GuidMajorType = MediaTypeGuids.Video, GuidSubtype = VideoFormatGuids.H264 };
        var trouves = MediaFactory.MFTEnumEx(TransformCategoryGuids.VideoEncoder,
            (uint)(genre | EnumFlag.EnumFlagSortandfilter), null, h264);
        return [.. trouves];
    }

    /// <summary>Un encodeur de Windows ou du constructeur de la carte graphique.</summary>
    private sealed class Transformation : IDisposable
    {
        private const int EntreeRequise = unchecked((int)0xC00D6D72);
        private const int FormatChange = unchecked((int)0xC00D6D61);
        private const int AucunEvenement = unchecked((int)0xC00D3E80);
        private const int EvenementEntree = 601;
        private const int EvenementSortie = 602;
        private const int SansAttendre = 1;
        private const int FournitSesTampons = 0x100;
        private const long DureeImage = 10_000_000 / Cadence; // unités de 100 ns
        private static readonly TimeSpan AttenteMaximum = TimeSpan.FromSeconds(1);
        private static readonly Guid NomConvivial = new("314ffbae-5b41-4c95-9c19-4e7d586face3");

        private readonly IMFTransform _mft;
        private readonly IMFMediaEventGenerator? _evenements;
        private readonly Reglages _reglages;
        private readonly int _largeur;
        private readonly int _hauteur;
        private int _entreesPermises;
        private int _sortiesPretes;
        private long _numero;

        public Transformation(IMFActivate source, int largeur, int hauteur, int debit)
        {
            (_largeur, _hauteur) = (largeur, hauteur);
            Nom = source.GetString(NomConvivial);
            _mft = source.ActivateObject<IMFTransform>();
            try
            {
                if (EstAsynchrone(_mft))
                {
                    _mft.Attributes.Set(TransformAttributeKeys.TransformAsyncUnlock, 1u);
                    _evenements = _mft.QueryInterface<IMFMediaEventGenerator>();
                }
                _reglages = new Reglages(_mft);
                // À débit constant, un encodeur matériel ajoute du remplissage et ignore les
                // changements de débit : il est réglé à débit variable plafonné.
                _reglages.Definir(Reglages.ModeDebit, _evenements is null ? 0u : 1u);
                ChangerDebit(debit);
                _reglages.Definir(Reglages.FaibleLatence, true);
                _reglages.Definir(Reglages.ImagesB, 0u);
                // Les images clés viennent des demandes du téléphone, pas d'un rythme fixe.
                _reglages.Definir(Reglages.EcartImagesCles, 100_000u);
                using (var sortie = Type(VideoFormatGuids.H264))
                {
                    sortie.Set(MediaTypeAttributeKeys.AvgBitrate, (uint)debit);
                    sortie.Set(MediaTypeAttributeKeys.Mpeg2Profile, 256u); // « constrained baseline »
                    _mft.SetOutputType(0, sortie, 0);
                }
                using (var entree = Type(VideoFormatGuids.NV12)) _mft.SetInputType(0, entree, 0);
                _mft.ProcessMessage(TMessageType.MessageNotifyBeginStreaming, 0);
                _mft.ProcessMessage(TMessageType.MessageNotifyStartOfStream, 0);
            }
            catch
            {
                Dispose();
                throw;
            }
        }

        public string Nom { get; }

        public void ChangerDebit(int debit)
        {
            _reglages.Definir(Reglages.DebitMoyen, (uint)debit);
            _reglages.Definir(Reglages.DebitMaximum, (uint)debit);
        }

        public byte[] Encoder(ImageEcran image, bool imageCle)
        {
            if (imageCle) _reglages.Definir(Reglages.ForcerImageCle, 1u);
            using var entree = Preparer(image);
            if (_evenements is null)
            {
                _mft.ProcessInput(0, entree, 0);
                return Completer(LireSortie() ?? []);
            }
            Attendre(() => _entreesPermises > 0);
            _entreesPermises--;
            _mft.ProcessInput(0, entree, 0);
            while (true)
            {
                Attendre(() => _sortiesPretes > 0);
                _sortiesPretes--;
                if (LireSortie() is { } sortie) return Completer(sortie);
            }
        }

        public void Dispose()
        {
            _reglages?.Dispose();
            _evenements?.Dispose();
            try
            {
                using var arret = _mft.QueryInterfaceOrNull<IMFShutdown>();
                arret?.Shutdown();
            }
            catch (SharpGenException)
            {
            }
            _mft.Dispose();
        }

        private static bool EstAsynchrone(IMFTransform mft)
        {
            try
            {
                return mft.Attributes.GetUInt32(TransformAttributeKeys.TransformAsync) != 0;
            }
            catch (SharpGenException)
            {
                return false;
            }
        }

        private IMFMediaType Type(Guid format)
        {
            var type = MediaFactory.MFCreateMediaType();
            type.Set(MediaTypeAttributeKeys.MajorType, MediaTypeGuids.Video);
            type.Set(MediaTypeAttributeKeys.Subtype, format);
            type.Set(MediaTypeAttributeKeys.InterlaceMode, 2u); // progressif
            type.Set(MediaTypeAttributeKeys.YuvMatrix, 1u); // BT.709
            type.Set(MediaTypeAttributeKeys.VideoPrimaries, 2u); // BT.709
            type.Set(MediaTypeAttributeKeys.TransferFunction, 5u); // BT.709
            type.Set(MediaTypeAttributeKeys.VideoNominalRange, 2u); // 16 à 235
            MediaFactory.MFSetAttributeSize(type, MediaTypeAttributeKeys.FrameSize, (uint)_largeur, (uint)_hauteur).CheckError();
            MediaFactory.MFSetAttributeRatio(type, MediaTypeAttributeKeys.FrameRate, Cadence, 1).CheckError();
            return type;
        }

        private IMFSample Preparer(ImageEcran image)
        {
            var taille = _largeur * _hauteur * 3 / 2;
            using var tampon = MediaFactory.MFCreateMemoryBuffer(taille);
            tampon.Lock(out var pixels, out _, out _);
            try
            {
                ConversionNv12.Convertir(image, _largeur, _hauteur, pixels);
            }
            finally
            {
                tampon.Unlock();
            }
            tampon.CurrentLength = taille;
            var echantillon = MediaFactory.MFCreateSample();
            echantillon.AddBuffer(tampon);
            echantillon.SampleTime = _numero++ * DureeImage;
            echantillon.SampleDuration = DureeImage;
            return echantillon;
        }

        private void Attendre(Func<bool> pret)
        {
            var chrono = Stopwatch.StartNew();
            while (!pret())
            {
                try
                {
                    using var evenement = _evenements!.GetEvent(SansAttendre);
                    if ((int)evenement.EventType == EvenementEntree) _entreesPermises++;
                    else if ((int)evenement.EventType == EvenementSortie) _sortiesPretes++;
                }
                catch (SharpGenException e) when (e.ResultCode.Code == AucunEvenement)
                {
                    if (chrono.Elapsed > AttenteMaximum) throw new TimeoutException("Encodeur muet");
                    Thread.Sleep(1);
                }
            }
        }

        /// <summary>Renvoie null si l'encodeur n'a pas produit d'image.</summary>
        private byte[]? LireSortie()
        {
            while (true)
            {
                var flux = _mft.GetOutputStreamInfo(0);
                using var fourni = (flux.Flags & FournitSesTampons) == 0 ? Vide(Math.Max(flux.Size, _largeur * _hauteur)) : null;
                var donnees = new OutputDataBuffer { Sample = fourni! };
                var r = _mft.ProcessOutput(ProcessOutputFlags.None, 1, ref donnees, out _);
                donnees.Events?.Dispose();
                if (r.Code == EntreeRequise) return null;
                if (r.Code == FormatChange)
                {
                    using var type = _mft.GetOutputAvailableType(0, 0);
                    _mft.SetOutputType(0, type, 0);
                    if (_evenements is not null) return null;
                    continue;
                }
                r.CheckError();
                using var recu = fourni is null ? donnees.Sample : null;
                using var tampon = donnees.Sample.ConvertToContiguousBuffer();
                tampon.Lock(out var p, out _, out var taille);
                try
                {
                    var octets = new byte[taille];
                    Marshal.Copy(p, octets, 0, taille);
                    return octets;
                }
                finally
                {
                    tampon.Unlock();
                }
            }
        }

        private static IMFSample Vide(int taille)
        {
            using var tampon = MediaFactory.MFCreateMemoryBuffer(taille);
            var echantillon = MediaFactory.MFCreateSample();
            echantillon.AddBuffer(tampon);
            return echantillon;
        }

        /// <summary>Certains encodeurs donnent les paramètres du flux à part : une image clé doit les contenir.</summary>
        private byte[] Completer(byte[] image)
        {
            if (!Contient(image, 5) || Contient(image, 7)) return image;
            using var type = _mft.GetOutputCurrentType(0);
            return [.. type.GetBlob(MediaTypeAttributeKeys.MpegSequenceHeader), .. image];
        }

        private static bool Contient(ReadOnlySpan<byte> h264, int unite)
        {
            for (int i; (i = h264.IndexOf("\0\0\u0001"u8)) >= 0 && i + 3 < h264.Length; h264 = h264[(i + 3)..])
                if ((h264[i + 3] & 0x1F) == unite)
                    return true;
            return false;
        }
    }

    /// <summary>Interface ICodecAPI de l'encodeur. Un réglage que l'encodeur ne connaît pas est ignoré.</summary>
    private sealed unsafe class Reglages : IDisposable
    {
        public static readonly Guid ModeDebit = new("1c0608e9-370c-4710-8a58-cb6181c42423");
        public static readonly Guid DebitMoyen = new("f7222374-2144-4815-b550-a37f8e12ee52");
        public static readonly Guid DebitMaximum = new("9651eae4-39b9-4ebf-85ef-d7f444ec7465");
        public static readonly Guid FaibleLatence = new("9c27891a-ed7a-40e1-88e8-b22727a024ee");
        public static readonly Guid ImagesB = new("8d390aac-dc5c-4200-b57f-814d04babab2");
        public static readonly Guid EcartImagesCles = new("95f31b26-95a4-41aa-9303-246a7fc6eef1");
        public static readonly Guid ForcerImageCle = new("398c1b98-8353-475a-9ef2-8f265d260345");

        private const int RangSetValue = 9;
        private const ushort Entier = 19; // VT_UI4
        private const ushort Booleen = 11; // VT_BOOL
        private readonly nint _api;

        public Reglages(IMFTransform mft)
        {
            var interfaceCodec = new Guid("901db4c7-31ce-41a2-85dc-8fa0bf41b8da");
            Marshal.ThrowExceptionForHR(Marshal.QueryInterface(mft.NativePointer, in interfaceCodec, out _api));
        }

        public void Definir(Guid reglage, uint valeur) => Definir(reglage, new Variant { Type = Entier, Valeur = valeur });

        public void Definir(Guid reglage, bool valeur) =>
            Definir(reglage, new Variant { Type = Booleen, Valeur = valeur ? 0xFFFFu : 0 });

        public void Dispose() => Marshal.Release(_api);

        private void Definir(Guid reglage, Variant valeur) =>
            _ = ((delegate* unmanaged[Stdcall]<nint, Guid*, Variant*, int>)(*(void***)_api)[RangSetValue])(_api, &reglage, &valeur);

        [StructLayout(LayoutKind.Sequential, Size = 24)]
        private struct Variant
        {
            public ushort Type;
            private readonly ushort _reserve1, _reserve2, _reserve3;
            public ulong Valeur;
        }
    }
}
