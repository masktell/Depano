using Depano.Commun;
using System.Diagnostics;
using Depano.Windows.Entrees;
using Vortice.Direct3D;
using Vortice.Direct3D11;
using Vortice.DXGI;
using static Vortice.Direct3D11.D3D11;
using static Vortice.DXGI.DXGI;

namespace Depano.Windows.Capture;

/// <summary>
/// Capture d'un écran par duplication DXGI. Toute exception, notamment au
/// changement de bureau, signifie qu'il faut recréer l'objet.
/// </summary>
internal sealed class CaptureDxgi : ICaptureZone
{
    private readonly ID3D11Device _carte;
    private readonly IDXGIOutputDuplication _duplication;
    private readonly ID3D11Texture2D _tampon;

    public CaptureDxgi(Zone zone)
    {
        using var fabrique = CreateDXGIFactory1<IDXGIFactory1>();
        using var sortie = TrouverEcran(fabrique, zone, out var adaptateur);
        using (adaptateur)
        {
            D3D11CreateDevice(adaptateur, DriverType.Unknown, DeviceCreationFlags.BgraSupport,
                null!, out _carte!).CheckError();
        }

        try
        {
            _duplication = sortie.DuplicateOutput(_carte);
            var mode = _duplication.Description;
            if (mode.Rotation is not (ModeRotation.Identity or ModeRotation.Unspecified))
                throw new NotSupportedException("Écran pivoté");
            Zone = new Zone(zone.X, zone.Y, (int)mode.ModeDescription.Width, (int)mode.ModeDescription.Height);
            _tampon = _carte.CreateTexture2D(new Texture2DDescription
            {
                Width = mode.ModeDescription.Width,
                Height = mode.ModeDescription.Height,
                MipLevels = 1,
                ArraySize = 1,
                Format = Format.B8G8R8A8_UNorm,
                SampleDescription = new SampleDescription(1, 0),
                Usage = ResourceUsage.Staging,
                CPUAccessFlags = CpuAccessFlags.Read,
            });
        }
        catch
        {
            _duplication?.Dispose();
            _carte.Dispose();
            throw;
        }
    }

    public Zone Zone { get; }

    public ImageEcran? Capturer(int attenteMs)
    {
        var chrono = Stopwatch.StartNew();
        do
        {
            var reste = Math.Max(0, attenteMs - (int)chrono.ElapsedMilliseconds);
            var resultat = _duplication.AcquireNextFrame((uint)reste, out var infos, out var ressource);
            if (resultat == Vortice.DXGI.ResultCode.WaitTimeout) return null;
            resultat.CheckError();
            try
            {
                if (infos.LastPresentTime == 0) continue; // seul le pointeur a bougé
                using var texture = ressource!.QueryInterface<ID3D11Texture2D>();
                _carte.ImmediateContext.CopyResource(_tampon, texture);
            }
            finally
            {
                ressource?.Dispose();
                _duplication.ReleaseFrame();
            }
            return Lire();
        } while (chrono.ElapsedMilliseconds < attenteMs);
        return null;
    }

    public void Dispose()
    {
        _tampon.Dispose();
        _duplication.Dispose();
        _carte.Dispose();
    }

    private unsafe ImageEcran Lire()
    {
        var ligne = Zone.Largeur * 4;
        var pixels = new byte[ligne * Zone.Hauteur];
        var source = _carte.ImmediateContext.Map(_tampon, 0, MapMode.Read);
        try
        {
            for (var y = 0; y < Zone.Hauteur; y++)
                new ReadOnlySpan<byte>((byte*)source.DataPointer + y * (long)source.RowPitch, ligne)
                    .CopyTo(pixels.AsSpan(y * ligne));
        }
        finally
        {
            _carte.ImmediateContext.Unmap(_tampon, 0);
        }
        return new ImageEcran(pixels, Zone.Largeur, Zone.Hauteur);
    }

    private static IDXGIOutput1 TrouverEcran(IDXGIFactory1 fabrique, Zone zone, out IDXGIAdapter1 adaptateur)
    {
        for (uint a = 0; fabrique.EnumAdapters1(a, out adaptateur!).Success; a++)
        {
            for (uint s = 0; adaptateur.EnumOutputs(s, out var sortie).Success; s++)
            {
                using (sortie)
                {
                    var position = sortie!.Description.DesktopCoordinates;
                    if (position.Left == zone.X && position.Top == zone.Y && sortie.Description.AttachedToDesktop)
                        return sortie.QueryInterface<IDXGIOutput1>();
                }
            }
            adaptateur.Dispose();
        }
        throw new InvalidOperationException("Écran introuvable");
    }
}
