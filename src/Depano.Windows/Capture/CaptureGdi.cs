using Depano.Commun;
using System.ComponentModel;
using Depano.Windows.Bureau;
using Depano.Windows.Entrees;
using global::Windows.Win32;
using global::Windows.Win32.Foundation;
using global::Windows.Win32.Graphics.Gdi;

namespace Depano.Windows.Capture;

/// <summary>Capture d'un écran par copie GDI, plus lente mais toujours disponible.</summary>
internal sealed class CaptureGdi(Zone zone) : ICaptureZone
{
    private byte[]? _precedente;

    public Zone Zone => zone;

    public ImageEcran? Capturer(int attenteMs)
    {
        PixelsPhysiques.Activer();
        var image = Copier(zone);
        if (_precedente is not null && image.AsSpan().SequenceEqual(_precedente))
        {
            Thread.Sleep(Math.Min(attenteMs, 100));
            return null;
        }
        _precedente = image;
        return new ImageEcran(image, zone.Largeur, zone.Hauteur);
    }

    /// <summary>La prochaine capture renverra une image, même identique.</summary>
    public void Oublier() => _precedente = null;

    public void Dispose() => Oublier();

    private static unsafe byte[] Copier(Zone zone)
    {
        var ecran = PInvoke.GetDC(HWND.Null);
        if (ecran.IsNull) throw new Win32Exception("Écran inaccessible");
        var memoire = PInvoke.CreateCompatibleDC(ecran);
        var bitmap = default(HBITMAP);
        try
        {
            var format = new BITMAPINFO();
            format.bmiHeader.biSize = (uint)sizeof(BITMAPINFOHEADER);
            format.bmiHeader.biWidth = zone.Largeur;
            format.bmiHeader.biHeight = -zone.Hauteur; // négatif : première ligne en haut
            format.bmiHeader.biPlanes = 1;
            format.bmiHeader.biBitCount = 32;

            void* pixels;
            bitmap = PInvoke.CreateDIBSection(ecran, &format, DIB_USAGE.DIB_RGB_COLORS, &pixels, HANDLE.Null, 0);
            if (bitmap.IsNull) throw new Win32Exception("Image GDI refusée");

            var ancien = PInvoke.SelectObject(memoire, (HGDIOBJ)bitmap.Value);
            var copie = PInvoke.BitBlt(memoire, 0, 0, zone.Largeur, zone.Hauteur, ecran, zone.X, zone.Y,
                ROP_CODE.SRCCOPY | ROP_CODE.CAPTUREBLT);
            PInvoke.GdiFlush();
            PInvoke.SelectObject(memoire, ancien);
            if (!copie) throw new Win32Exception("Copie GDI refusée");

            return new ReadOnlySpan<byte>(pixels, zone.Largeur * zone.Hauteur * 4).ToArray();
        }
        finally
        {
            if (!bitmap.IsNull) PInvoke.DeleteObject((HGDIOBJ)bitmap.Value);
            PInvoke.DeleteDC(memoire);
            _ = PInvoke.ReleaseDC(HWND.Null, ecran);
        }
    }
}
