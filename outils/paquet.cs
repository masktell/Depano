// Fabrique le paquet Debian : dotnet run outils/paquet.cs programme icone version sortie.deb licence…
using System.Formats.Tar;
using System.IO.Compression;
using System.Text;

var (programme, icone, version, sortie, licences) = (args[0], args[1], args[2], args[3], args[4..]);
const UnixFileMode lecture = (UnixFileMode)0b110_100_100, execution = (UnixFileMode)0b111_101_101;

var controle = $"""
    Package: depano-c
    Version: {version}
    Architecture: amd64
    Maintainer: masktell <120460589+masktell@users.noreply.github.com>
    Installed-Size: {new FileInfo(programme).Length / 1024}
    Depends: libc6 (>= 2.31), libssl3t64 | libssl3 | libssl1.1, libx11-6, libxext6, libxtst6, libxrandr2, libice6, libsm6, libfontconfig1, zlib1g
    Recommends: libpipewire-0.3-0t64 | libpipewire-0.3-0, xdg-desktop-portal
    Section: utils
    Priority: optional
    Homepage: https://github.com/masktell/Depano
    Description: Aide par un proche, depuis son smartphone
     Vous dictez un code, puis votre proche voit votre bureau et peut agir pour vous.

    """.Replace("\r", "");
var raccourci = """
    [Desktop Entry]
    Type=Application
    Name=Dépano C
    Comment=Se faire aider à distance par un proche
    Exec=/usr/bin/depano-c
    Icon=depano-c
    Terminal=false
    Categories=Utility;
    StartupWMClass=Depano-C

    """.Replace("\r", "");

var infos = Archive(("./control", Texte(controle), lecture));
var donnees = Archive(
    ("./usr/bin/depano-c", File.ReadAllBytes(programme), execution),
    ("./usr/share/applications/depano-c.desktop", Texte(raccourci), lecture),
    ("./usr/share/icons/hicolor/512x512/apps/depano-c.png", File.ReadAllBytes(icone), lecture),
    ("./usr/share/doc/depano-c/copyright", Texte(string.Join("\n", licences.Select(Licence))), lecture));

using var paquet = File.Create(sortie);
paquet.Write("!<arch>\n"u8);
Ajouter("debian-binary", "2.0\n"u8.ToArray());
Ajouter("control.tar.gz", infos);
Ajouter("data.tar.gz", donnees);
Console.WriteLine($"Prêt : {sortie}");

static string Licence(string fichier) => $"==== {Path.GetFileNameWithoutExtension(fichier)} ====\n\n{File.ReadAllText(fichier).Replace("\r", "")}";

static byte[] Texte(string texte) => new UTF8Encoding(false).GetBytes(texte);

void Ajouter(string nom, byte[] contenu)
{
    paquet.Write(Encoding.ASCII.GetBytes($"{nom,-16}{0,-12}{0,-6}{0,-6}{100644,-8}{contenu.Length,-10}`\n"));
    paquet.Write(contenu);
    if (contenu.Length % 2 == 1) paquet.WriteByte((byte)'\n');
}

static byte[] Archive(params (string Chemin, byte[] Contenu, UnixFileMode Droits)[] fichiers)
{
    using var memoire = new MemoryStream();
    using (var compresse = new GZipStream(memoire, CompressionLevel.Optimal, leaveOpen: true))
    using (var archive = new TarWriter(compresse, TarEntryFormat.Gnu))
    {
        var dossiers = new HashSet<string>();
        foreach (var (chemin, contenu, droits) in fichiers)
        {
            var parties = chemin.Split('/');
            for (var i = 1; i < parties.Length; i++)
            {
                var dossier = string.Join('/', parties[..i]) + "/";
                if (dossiers.Add(dossier)) archive.WriteEntry(new GnuTarEntry(TarEntryType.Directory, dossier) { Mode = execution, UserName = "root", GroupName = "root" });
            }
            archive.WriteEntry(new GnuTarEntry(TarEntryType.RegularFile, chemin) { Mode = droits, UserName = "root", GroupName = "root", DataStream = new MemoryStream(contenu) });
        }
    }
    return memoire.ToArray();
}
