# Dépano, essai des demandes administrateur : plan de réalisation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Voir et valider une demande administrateur Windows, et agir sur l'écran verrouillé, depuis un téléphone du réseau local.

**Architecture:** Un service système lance un agent système dans la session affichée. L'agent suit le bureau actif, capture l'écran et exécute les actions. Une page web de test, ouverte dans le navigateur du téléphone, remplace provisoirement l'application Android, WebRTC et le serveur. La bibliothèque `Depano.Windows` servira à l'application ; tout le contenu de `essais/` est jetable.

**Tech Stack:** C# / .NET 10, CsWin32, Vortice (Direct3D 11, DXGI), xUnit, QRCoder, PowerShell 5.1.

**Spec:** `docs/superpowers/specs/2026-12-26-aide-pc-windows-design.md` (étape 1 de « Ordre de réalisation »). Les étapes 2 à 4 feront l'objet de plans à venir, établis à partir des résultats de cet essai.

## Global Constraints

- Windows 10 (22H2) ou 11, 64 bits ; cible `net10.0-windows10.0.19041.0`, `win-x64`.
- Capture par DXGI Desktop Duplication, repli sur GDI si elle est indisponible.
- Actions par `SendInput` ; Ctrl+Alt+Suppr par `SendSAS`.
- À chaque fin de séance, toutes les touches et tous les boutons enfoncés sont relâchés.
- Documents, commentaires et messages de commit en français, décrivant seulement ce qui est fait.
- Service d'essai : démarrage manuel, arrêt automatique après 15 minutes, installé dans `C:\Program Files\DepanoEssai` (non modifiable par un utilisateur ordinaire).
- Accès d'essai : port TCP 47800, réseau privé et sous-réseau local seulement, jeton aléatoire de 128 bits renouvelé à chaque démarrage. La liaison n'étant pas chiffrée, ne saisir aucun vrai mot de passe pendant l'essai.
- Les scripts qui demandent des droits administrateur sont lancés par le propriétaire du PC.

## Review Focus

- Connexion du téléphone perdue pendant un glisser : bouton et touches relâchés (tâche 1).
- Deuxième écran placé à gauche, donc à coordonnées négatives : le clic tombe au bon endroit (tâche 1).
- Accents et émojis : le texte arrive exact, sans dépendre du clavier du PC (tâche 1).
- Message illisible ou jeton erroné : refusé, sans arrêter l'agent (tâches 1 et 4).
- Mise à l'échelle de Windows à 150 % : le clic tombe sous le doigt (tâche 5).

## Fichiers

| Fichier | Rôle |
|---|---|
| `src/Depano.Windows/Entrees/Coordonnees.cs` | Pixels de l'écran vers coordonnées absolues Windows |
| `src/Depano.Windows/Entrees/ActionDistante.cs` | Actions reçues et leur lecture |
| `src/Depano.Windows/Entrees/Injecteur.cs` | Exécution des actions, suivi des touches enfoncées |
| `src/Depano.Windows/Entrees/SortieWindows.cs` | Appels à `SendInput` |
| `src/Depano.Windows/Bureau/BureauActif.cs` | Rattachement au bureau qui reçoit les actions |
| `src/Depano.Windows/Capture/*.cs` | Capture DXGI et GDI |
| `src/Depano.Windows/Session/LanceurAgent.cs` | Lancement de l'agent dans la session affichée |
| `essais/Essai/` | Service, agent, page web, scripts |
| `tests/Depano.Windows.Tests/` | Tests de la bibliothèque |
| `tests/Essai.Tests/` | Tests de l'accès par jeton |

---

### Task 1 : Socle et traduction des actions

**Files:**
- Create: `.gitignore`, `Depano.sln`, `Directory.Build.props`, projets `src/Depano.Windows`, `tests/Depano.Windows.Tests`
- Create: `Coordonnees.cs`, `ActionDistante.cs`, `Injecteur.cs` (dans `src/Depano.Windows/Entrees/`)
- Test: `CoordonneesTests.cs`, `ActionDistanteTests.cs`, `InjecteurTests.cs`

**Interfaces:**
- Produces:
  - `record struct Zone(int X, int Y, int Largeur, int Hauteur)`
  - `static (int X, int Y) Coordonnees.VersAbsolu(int x, int y, Zone bureauVirtuel)`
  - `abstract record ActionDistante` ; dérivés `Deplacer(int X, int Y)`, `Bouton(BoutonSouris Quel, bool Enfonce)`, `Molette(int Delta)`, `Touche(ushort Code, bool Enfoncee)`, `Texte(string Valeur)`, `CtrlAltSuppr()`
  - `enum BoutonSouris { Gauche, Droit }`
  - `static bool ActionDistante.Lire(string json, out ActionDistante? action)`
  - `interface ISortie { void Deplacer(int x, int y); void Bouton(BoutonSouris b, bool enfonce); void Molette(int delta); void Touche(ushort code, bool enfoncee); void Unicode(char unite, bool enfoncee); void CtrlAltSuppr(); }`
  - `class Injecteur(ISortie sortie) { void Executer(ActionDistante a); void ToutRelacher(); }`

- [ ] **Étape 1 : préparer les outils.** Vérifier `dotnet --list-sdks`. Si aucune version 10 n'apparaît : `winget install Microsoft.DotNet.SDK.10`. Attendu : une ligne `10.0.x`.
- [ ] **Étape 2 : créer le dépôt et la solution.** `git init -b main`, `.gitignore` issu de `dotnet new gitignore`, solution et deux projets. `Directory.Build.props` : cible des contraintes, `Nullable` activé, avertissements traités comme erreurs. `dotnet build` : 0 erreur. Enregistrer ce socle et les documents dans un premier commit, puis créer la branche `essai-administrateur`.
- [ ] **Étape 3 : écrire les tests.** `SortieFictive` implémente `ISortie` et note chaque appel dans `List<string> Appels`, par exemple `"touche 17 bas"`, `"bouton Gauche haut"`, `"unicode 00E9 bas"`.

```csharp
[Theory]
[InlineData(0, 0, 0, 0)]
[InlineData(1919, 1079, 65535, 65535)]
public void Un_ecran(int x, int y, int ax, int ay) =>
    Assert.Equal((ax, ay), Coordonnees.VersAbsolu(x, y, new Zone(0, 0, 1920, 1080)));

[Theory]
[InlineData(-1920, 0)]
[InlineData(1919, 65535)]
public void Second_ecran_a_gauche(int x, int ax) =>
    Assert.Equal(ax, Coordonnees.VersAbsolu(x, 0, new Zone(-1920, 0, 3840, 1080)).X);

[Fact]
public void Position_hors_du_bureau_ramenee_au_bord() =>
    Assert.Equal((65535, 0), Coordonnees.VersAbsolu(5000, -10, new Zone(0, 0, 1920, 1080)));

[Theory]
[InlineData("""{"t":"deplacer","x":10,"y":20}""", typeof(Deplacer))]
[InlineData("""{"t":"bouton","b":"droit","bas":true}""", typeof(Bouton))]
[InlineData("""{"t":"molette","d":-120}""", typeof(Molette))]
[InlineData("""{"t":"touche","c":27,"bas":true}""", typeof(Touche))]
[InlineData("""{"t":"texte","v":"é"}""", typeof(Texte))]
[InlineData("""{"t":"sas"}""", typeof(CtrlAltSuppr))]
public void Message_valide(string json, Type attendu)
{
    Assert.True(ActionDistante.Lire(json, out var a));
    Assert.IsType(attendu, a);
}

[Theory]
[InlineData("")]
[InlineData("pas du json")]
[InlineData("[]")]
[InlineData("""{"t":"inconnu"}""")]
[InlineData("""{"t":"deplacer","x":"a"}""")]
[InlineData("""{"t":"touche","c":99999,"bas":true}""")]
public void Message_invalide_refuse(string json) =>
    Assert.False(ActionDistante.Lire(json, out _));

[Fact]
public void Accent_et_emoji_envoyes_en_unicode()
{
    var s = new SortieFictive();
    new Injecteur(s).Executer(new Texte("é😀"));
    Assert.Equal(new[] { "unicode 00E9 bas", "unicode 00E9 haut",
        "unicode D83D bas", "unicode D83D haut",
        "unicode DE00 bas", "unicode DE00 haut" }, s.Appels);
}

[Fact]
public void Tout_relacher_ne_relache_que_ce_qui_est_enfonce()
{
    var s = new SortieFictive();
    var i = new Injecteur(s);
    i.Executer(new Touche(17, true));
    i.Executer(new Touche(65, true));
    i.Executer(new Touche(65, false));
    i.Executer(new Bouton(BoutonSouris.Gauche, true));
    s.Appels.Clear();
    i.ToutRelacher();
    i.ToutRelacher();
    Assert.Equal(new[] { "touche 17 haut", "bouton Gauche haut" }, s.Appels);
}
```

- [ ] **Étape 4 : constater l'échec.** `dotnet test` : échec de compilation, types absents.
- [ ] **Étape 5 : écrire les trois fichiers** selon les signatures ci-dessus. Formule : `arrondi((x - X) * 65535 / (Largeur - 1))`, après avoir ramené la position dans la zone. Codes de touche acceptés : 1 à 254. Texte limité à 1 000 caractères par message.
- [ ] **Étape 6 : vérifier.** `dotnet test` : tout réussit.
- [ ] **Étape 7 : enregistrer.** `git commit -m "Ajoute la traduction des actions distantes"`

### Task 2 : Bureau actif, capture et actions Windows

**Files:**
- Create: `Bureau/BureauActif.cs`, `Capture/ICaptureEcran.cs`, `Capture/CaptureDxgi.cs`, `Capture/CaptureGdi.cs`, `Capture/CaptureEcran.cs`, `Entrees/SortieWindows.cs`, `NativeMethods.txt` (dans `src/Depano.Windows/`)
- Test: `tests/Depano.Windows.Tests/CaptureTests.cs`

**Interfaces:**
- Consumes: `Zone`, `ISortie`, `Coordonnees`
- Produces:
  - `class BureauActif : IDisposable { string Nom { get; } bool Suivre(); }` : `Suivre` rattache le fil appelant au bureau actif et renvoie `true` si ce bureau a changé
  - `record ImageEcran(byte[] Bgra, int Largeur, int Hauteur)`
  - `interface ICaptureEcran : IDisposable { Zone Zone { get; } ImageEcran? Capturer(int attenteMs); }` : `null` si l'image n'a pas changé
  - `class CaptureEcran : ICaptureEcran` : DXGI, puis GDI en repli ; `string Methode { get; }` vaut `"DXGI"` ou `"GDI"`
  - `class SortieWindows(Action demanderCtrlAltSuppr) : ISortie`

- [ ] **Étape 1 : écrire les tests**, avec `[Trait("Type", "Bureau")]`, car ils exigent une session Windows ouverte.

```csharp
[Fact]
public void Capture_l_ecran_principal()
{
    using var c = new CaptureEcran();
    var i = c.Capturer(1000);
    Assert.NotNull(i);
    Assert.Equal((c.Zone.Largeur, c.Zone.Hauteur), (i.Largeur, i.Hauteur));
    Assert.Equal(i.Largeur * i.Hauteur * 4, i.Bgra.Length);
    Assert.Contains(i.Bgra, o => o != 0 && o != 255);
}

[Fact]
public void Suit_le_bureau_normal() => Dans_un_fil_dedie(() =>
{
    using var b = new BureauActif();
    Assert.True(b.Suivre());
    Assert.Equal("Default", b.Nom);
    Assert.False(b.Suivre());
});
```

- [ ] **Étape 2 : constater l'échec.** `dotnet test --filter Type=Bureau` : échec de compilation.
- [ ] **Étape 3 : écrire `BureauActif`.** `OpenInputDesktop`, `GetUserObjectInformation(UOI_NAME)`, `SetThreadDesktop`. La capture et les actions s'exécutent chacune sur un fil dédié, sans fenêtre, qui possède son propre `BureauActif`. L'ancien descripteur se ferme après le rattachement au nouveau.
- [ ] **Étape 4 : écrire la capture** de l'écran principal, en pixels physiques. Sur `DXGI_ERROR_ACCESS_LOST`, recréer la duplication ; après 3 échecs consécutifs, passer à GDI et retenter DXGI au changement de bureau suivant. Après chaque recréation, renvoyer une image complète.
- [ ] **Étape 5 : écrire `SortieWindows`.** `MOUSEEVENTF_ABSOLUTE | MOUSEEVENTF_VIRTUALDESK` pour les déplacements, `KEYEVENTF_UNICODE` pour le texte, `KEYEVENTF_EXTENDEDKEY` pour les flèches, Suppr, Origine, Fin, Page préc., Page suiv., Inser et Windows. `CtrlAltSuppr` appelle `demanderCtrlAltSuppr`.
- [ ] **Étape 6 : vérifier.** `dotnet test` : tout réussit.
- [ ] **Étape 7 : enregistrer.** `git commit -m "Ajoute la capture et les actions sur le bureau actif"`

### Task 3 : Service et lancement de l'agent

**Files:**
- Create: `src/Depano.Windows/Session/LanceurAgent.cs`
- Create: `essais/Essai/Essai.csproj`, `Program.cs`, `ServiceEssai.cs`, `Agent.cs`, `app.manifest`, `installer.ps1`, `desinstaller.ps1`

**Interfaces:**
- Consumes: `CaptureEcran`, `BureauActif`, `Injecteur`, `SortieWindows`
- Produces:
  - `static Process LanceurAgent.Lancer(string executable, string arguments)`
  - `Essai.exe service` et `Essai.exe agent`
  - `class Agent { Task Executer(string jeton, CancellationToken arret); }`
  - Journal : `C:\ProgramData\DepanoEssai\journal.txt`

- [ ] **Étape 1 : écrire `LanceurAgent`.** Session obtenue par `WTSGetActiveConsoleSessionId`. Dupliquer le jeton du service, fixer `TokenSessionId`, puis `CreateProcessAsUser` sur `winsta0\default`. L'agent est placé dans un objet Job `KILL_ON_JOB_CLOSE` : il s'arrête toujours avec le service.
- [ ] **Étape 2 : écrire le service.** Nom `DepanoEssai`, compte LocalSystem, démarrage manuel, arrêt au bout de 15 minutes ou à la fin de l'agent. Il génère le jeton d'accès et le transmet à l'agent par l'entrée standard, jamais dans la ligne de commande. Il appelle `SendSAS(false)` au signal de l'événement `Global\DepanoEssaiSas`, accessible au seul compte système.
- [ ] **Étape 3 : écrire l'agent provisoire.** Il suit le bureau et capture. À chaque changement, il écrit `bureau=<Nom> methode=<Methode> image=<L>x<H>` dans le journal. Manifeste : `PerMonitorV2`.
- [ ] **Étape 4 : écrire les scripts.**
  - `installer.ps1` publie, copie dans `C:\Program Files\DepanoEssai`, limite `C:\ProgramData\DepanoEssai` au système et aux administrateurs, crée le service et la règle de pare-feu (47800/TCP, profil privé, `LocalSubnet`). Il note l'ancienne valeur de `SoftwareSASGeneration` (`HKLM\SOFTWARE\Microsoft\Windows\CurrentVersion\Policies\System`), puis la fixe à 1.
  - `desinstaller.ps1` retire tout et rétablit la valeur d'origine, ou la supprime si elle n'existait pas.
- [ ] **Étape 5 : vérifier.** Dans un PowerShell administrateur : `.\installer.ps1`, puis `Start-Service DepanoEssai`. Ouvrir une demande administrateur (`Start-Process notepad -Verb RunAs`), la refuser, puis verrouiller et déverrouiller le PC. Attendu : le journal montre `bureau=Default`, puis `bureau=Winlogon` avec une taille d'image non nulle, puis `bureau=Default`.
- [ ] **Étape 6 : vérifier l'arrêt.** `Stop-Service DepanoEssai` : plus aucun processus `Essai.exe`.
- [ ] **Étape 7 : enregistrer.** `git commit -m "Ajoute le service et l'agent d'essai"`

### Task 4 : Page de contrôle sur le téléphone

**Files:**
- Create: `essais/Essai/AccesJeton.cs`, `essais/Essai/ServeurEssai.cs`, `essais/Essai/page.html` (ressource incorporée)
- Modify: `essais/Essai/Agent.cs`, `essais/Essai/installer.ps1`
- Create: `essais/Essai/demarrer.ps1`
- Test: `tests/Essai.Tests/AccesJetonTests.cs`

**Interfaces:**
- Consumes: `ActionDistante.Lire`, `Injecteur`, `CaptureEcran`
- Produces: `class AccesJeton(string jeton) { bool Verifier(string? recu); bool Bloque { get; } }`

- [ ] **Étape 1 : écrire les tests.**

```csharp
private const string Jeton = "00112233445566778899aabbccddeeff";

[Fact]
public void Bon_jeton_accepte() => Assert.True(new AccesJeton(Jeton).Verifier(Jeton));

[Theory]
[InlineData(null)]
[InlineData("")]
[InlineData("00112233445566778899aabbccddeef0")]
public void Mauvais_jeton_refuse(string? recu) =>
    Assert.False(new AccesJeton(Jeton).Verifier(recu));

[Fact]
public void Bloque_apres_dix_erreurs()
{
    var a = new AccesJeton(Jeton);
    for (var n = 0; n < 10; n++) a.Verifier("faux");
    Assert.True(a.Bloque);
    Assert.False(a.Verifier(Jeton));
}
```

- [ ] **Étape 2 : constater l'échec.** `dotnet test` : échec de compilation, `AccesJeton` absent.
- [ ] **Étape 3 : écrire `AccesJeton`** avec `CryptographicOperations.FixedTimeEquals`, puis `dotnet test` : tout réussit.
- [ ] **Étape 4 : écrire `ServeurEssai`** avec `HttpListener` : `GET /` renvoie la page, `/ws` ouvre le WebSocket. Le premier message doit être le jeton, sous 5 secondes, sinon la connexion est fermée. Une seule connexion à la fois. Images JPEG (qualité 70) en messages binaires, 10 par seconde au plus, seulement quand l'écran change. Messages entrants limités à 8 Kio ; un message invalide est ignoré. À la fermeture : `ToutRelacher()`.
- [ ] **Étape 5 : écrire `page.html`.** Le jeton est lu dans la partie `#` de l'adresse. Image ajustée à la largeur, toucher pour cliquer, appui long pour le clic droit, champ de texte, boutons Échap, Entrée, Tab, Windows, Ctrl+Alt+Suppr. Les positions sont converties en pixels de l'image reçue.
- [ ] **Étape 6 : écrire `demarrer.ps1`.** Il démarre le service et affiche un QR code (QRCoder) de l'adresse `http://<IP locale>:47800/#<jeton>`. Le service écrit cette adresse dans `C:\ProgramData\DepanoEssai\adresse.txt`, supprimé à l'arrêt.
- [ ] **Étape 7 : vérifier.** Réinstaller, démarrer, scanner le QR code : l'écran du PC apparaît et un toucher ouvre le menu Démarrer.
- [ ] **Étape 8 : enregistrer.** `git commit -m "Ajoute la page de contrôle d'essai"`

### Task 5 : Essai réel et bilan

**Files:**
- Create: `docs/essais/demandes-administrateur.md`

- [ ] **Étape 1 : réaliser chaque essai depuis le téléphone** et noter « réussi » ou « échec », avec les faits observés.

| Essai | Résultat attendu |
|---|---|
| Demande administrateur, bouton Oui | Demande visible, puis acceptée par un toucher |
| Demande administrateur, bouton Non | Demande visible, puis refusée |
| Agir dans un programme lancé en administrateur | Clics et texte pris en compte |
| Windows+L, puis retour | Écran verrouillé visible, champ de saisie atteignable |
| Ctrl+Alt+Suppr | Écran de sécurité affiché, puis fermé par Échap |
| Texte « Été à 10 €, ça va ? » dans le Bloc-notes | Texte identique |
| Mise à l'échelle de Windows à 150 % | Les clics tombent sous le doigt |
| Wi-Fi du téléphone coupé pendant un appui | Aucune touche ni aucun bouton ne reste enfoncé |

- [ ] **Étape 2 : écrire le bilan** : version de Windows, résultats du tableau, méthode de capture relevée sur chaque bureau, conséquences pour la suite.
- [ ] **Étape 3 : nettoyer le PC.** `.\desinstaller.ps1` en administrateur. Attendu : service, règle de pare-feu et dossiers absents, `SoftwareSASGeneration` dans son état d'origine.
- [ ] **Étape 4 : enregistrer.** `git commit -m "Ajoute le bilan de l'essai administrateur"`

**L'essai est concluant** si les deux essais de demande administrateur et celui de l'écran verrouillé réussissent. Sinon, la conception est revue avant tout autre développement.
