using System.Runtime.InteropServices;

namespace Depano.Linux.X11;

/// <summary>Fonctions de X11 utilisées. Ces bibliothèques sont présentes sur tous les bureaux Linux.</summary>
internal static unsafe class Bibliotheque
{
    private const string X = "libX11.so.6", Ext = "libXext.so.6", Test = "libXtst.so.6", Randr = "libXrandr.so.2";

    public const int ZPixmap = 2;
    public const ulong TousLesPlans = ulong.MaxValue;
    private static readonly GestionErreur Ignorer = (_, _) => 0;

    /// <summary>Par défaut, une erreur X11 arrête tout le programme, même si un écran vient d'être débranché.</summary>
    static Bibliotheque()
    {
        _ = XInitThreads();
        _ = XSetErrorHandler(Ignorer);
    }

    public delegate int GestionErreur(nint affichage, nint erreur);

    [StructLayout(LayoutKind.Sequential)]
    public struct Image
    {
        public int Largeur, Hauteur, Decalage, Format;
        public byte* Donnees;
        public int OrdreOctets, Unite, OrdreBits, Marge, Profondeur, OctetsParLigne, BitsParPixel;
        public ulong Rouge, Vert, Bleu;
        public nint Libre;
        public nint Creer;
        public delegate* unmanaged<Image*, int> Detruire;
    }

    [StructLayout(LayoutKind.Sequential)]
    public struct MemoirePartagee
    {
        public ulong Segment;
        public int Numero;
        public nint Adresse;
        public int LectureSeule;
    }

    [StructLayout(LayoutKind.Sequential)]
    public struct Moniteur
    {
        public ulong Nom;
        public int Principal, Automatique, NombreSorties, X, Y, Largeur, Hauteur, LargeurMm, HauteurMm;
        public nint Sorties;
    }

    [DllImport(X)] private static extern int XInitThreads();
    [DllImport(X)] private static extern nint XSetErrorHandler(GestionErreur gestion);
    [DllImport(X)] public static extern nint XOpenDisplay(string? nom);
    [DllImport(X)] public static extern int XCloseDisplay(nint affichage);
    [DllImport(X)] public static extern int XDefaultScreen(nint affichage);
    [DllImport(X)] public static extern ulong XDefaultRootWindow(nint affichage);
    [DllImport(X)] public static extern nint XDefaultVisual(nint affichage, int ecran);
    [DllImport(X)] public static extern int XDefaultDepth(nint affichage, int ecran);
    [DllImport(X)] public static extern int XSync(nint affichage, int jeter);
    [DllImport(X)] public static extern int XFlush(nint affichage);
    [DllImport(X)] public static extern int XFree(nint donnees);
    [DllImport(X)] public static extern Image* XGetImage(nint affichage, ulong fenetre, int x, int y, uint largeur, uint hauteur, ulong plans, int format);
    [DllImport(X)] public static extern int XDisplayKeycodes(nint affichage, out int minimum, out int maximum);
    [DllImport(X)] public static extern ulong* XGetKeyboardMapping(nint affichage, byte premier, int nombre, out int parTouche);
    [DllImport(X)] public static extern int XChangeKeyboardMapping(nint affichage, int premier, int parTouche, ulong* symboles, int nombre);
    [DllImport(X)] public static extern byte XKeysymToKeycode(nint affichage, ulong symbole);

    [DllImport(X)] public static extern ulong XCreateSimpleWindow(nint affichage, ulong parent, int x, int y, uint largeur, uint hauteur, uint bord, ulong couleurBord, ulong fond);
    [DllImport(X)] public static extern ulong XInternAtom(nint affichage, string nom, int existant);
    [DllImport(X)] public static extern int XSetSelectionOwner(nint affichage, ulong selection, ulong fenetre, ulong instant);
    [DllImport(X)] public static extern ulong XGetSelectionOwner(nint affichage, ulong selection);
    [DllImport(X)] public static extern int XConvertSelection(nint affichage, ulong selection, ulong format, ulong propriete, ulong fenetre, ulong instant);
    [DllImport(X)] public static extern int XGetWindowProperty(nint affichage, ulong fenetre, ulong propriete, long debut, long longueur, int supprimer, ulong typeVoulu, out ulong type, out int format, out ulong nombre, out ulong reste, out nint donnees);
    [DllImport(X)] public static extern int XChangeProperty(nint affichage, ulong fenetre, ulong propriete, ulong type, int format, int mode, void* donnees, int nombre);
    [DllImport(X)] public static extern int XSendEvent(nint affichage, ulong fenetre, int propager, long masque, ulong* evenement);
    [DllImport(X)] public static extern int XPending(nint affichage);
    [DllImport(X)] public static extern int XNextEvent(nint affichage, ulong* evenement);

    [DllImport(Ext)] public static extern int XShmQueryExtension(nint affichage);
    [DllImport(Ext)] public static extern Image* XShmCreateImage(nint affichage, nint visuel, uint profondeur, int format, nint donnees, MemoirePartagee* memoire, uint largeur, uint hauteur);
    [DllImport(Ext)] public static extern int XShmAttach(nint affichage, MemoirePartagee* memoire);
    [DllImport(Ext)] public static extern int XShmDetach(nint affichage, MemoirePartagee* memoire);
    [DllImport(Ext)] public static extern int XShmGetImage(nint affichage, ulong fenetre, Image* image, int x, int y, ulong plans);

    [DllImport(Test)] public static extern int XTestFakeMotionEvent(nint affichage, int ecran, int x, int y, ulong delai);
    [DllImport(Test)] public static extern int XTestFakeButtonEvent(nint affichage, uint bouton, int enfonce, ulong delai);
    [DllImport(Test)] public static extern int XTestFakeKeyEvent(nint affichage, uint touche, int enfoncee, ulong delai);

    [DllImport(Randr)] public static extern Moniteur* XRRGetMonitors(nint affichage, ulong fenetre, int actifs, out int nombre);
    [DllImport(Randr)] public static extern void XRRFreeMonitors(Moniteur* moniteurs);

    [DllImport("libc")] public static extern int shmget(int cle, nuint taille, int options);
    [DllImport("libc")] public static extern nint shmat(int numero, nint adresse, int options);
    [DllImport("libc")] public static extern int shmdt(nint adresse);
    [DllImport("libc")] public static extern int shmctl(int numero, int commande, nint tampon);
}
