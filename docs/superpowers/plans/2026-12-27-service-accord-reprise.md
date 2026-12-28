# Dépano, service, accord du parent et reprise : plan de réalisation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Le parent ouvre Dépano, dicte son code et accepte ; l'aidant prend la main, demandes administrateur comprises, et la séance survit à une coupure de 60 secondes.

**Architecture:** Un service Windows garde les secrets, parle au serveur et vérifie l'aidant. Après l'accord, il lance un agent système qui porte WebRTC ; la négociation passe du service à l'agent par deux tubes hérités. L'interface WPF, sans droits particuliers, dialogue avec le service par un canal nommé. Après une coupure, chaque appareil rejoint la même salle avec un billet, renouvelle ses clés, puis le PC propose une nouvelle connexion WebRTC.

**Tech Stack:** C# / .NET 10, WPF, SIPSorcery 10.0.24 ; Kotlin, Jetpack Compose ; Cloudflare Worker et Durable Object existants.

**Spec:** `docs/superpowers/specs/2026-12-26-aide-pc-windows-design.md` (seconde partie de l'étape 3 de « Ordre de réalisation »).

## Global Constraints

- Windows 10 (22H2) ou 11, 64 bits ; Android 10 (`minSdk 29`) ou plus récent.
- Code valable 5 minutes, à usage unique, annulé après 3 essais erronés.
- Sans réponse du parent sous 60 secondes, la demande est refusée. L'accord n'est demandé qu'après la vérification de l'aidant.
- Coupure réseau : reprise pendant 60 secondes, sans nouveau code ni nouvel accord. Au-delà, la séance est terminée.
- Redémarrage, déconnexion ou changement de session Windows : fin de séance. Verrouillage : la séance continue.
- Une seule séance à la fois par PC.
- Le service n'écoute sur aucun port réseau et ne contacte le serveur que lorsqu'un code est demandé.
- Le service traite tout message de l'interface, de l'agent et du serveur comme non fiable.
- Si l'interface se ferme, le service annule le code ou arrête la séance.
- À chaque fin de connexion, toutes les touches et tous les boutons enfoncés sont relâchés.
- Le journal ne contient ni image, ni frappe, ni code, ni mot de passe.
- Textes du parent : grande taille, sans terme technique, et ils disent quoi faire.
- Documents, commentaires et messages de commit en français, décrivant seulement ce qui est fait.

## Review Focus

- Le téléphone passe du Wi-Fi au mobile pendant un glisser : bouton relâché, puis reprise sans rien rejouer (tâches 1 et 2).
- Le parent ferme la fenêtre, ou clique deux fois sur « Accepter » : fin nette dans le premier cas, une seule séance dans le second (tâche 4).
- Un autre utilisateur Windows est connecté sur le même PC : il ne peut ni voir le code, ni répondre (tâche 4).
- L'aidant appuie sur STOP pendant une coupure : la séance ne reprend pas (tâches 1 et 2).
- Un écran est débranché pendant qu'il est affiché : retour à l'écran principal, clics justes (tâche 3).

## Messages

Avec le serveur, en clair :

| Sens | Message |
|---|---|
| Serveur → les deux, après `verifie` | `{"t":"billet","b":"<64 caractères hexadécimaux>"}`, un billet différent par appareil |
| Serveur → les deux, quand ils sont de nouveau réunis | `{"t":"retour"}` |
| Serveur → celui qui reste | `{"t":"depart"}` |
| L'un des deux → serveur | `{"t":"fin"}` : la salle est effacée |

Pour revenir : `/pc/<code>` ou `/aidant/<code>`, avec l'en-tête `Depano-Billet`. Le PC présente aussi sa clé d'installation.

Entre les deux appareils, à travers le serveur :

| Sens | Message |
|---|---|
| Les deux, après `retour` | `{"e":"r","a":"<32 octets aléatoires, base64>"}`, en clair |
| Téléphone → PC, chiffré | `{"k":"reprendre"}` : demande une nouvelle connexion |
| Les deux, chiffré | `offre`, `reponse` et `candidat` portent un numéro de connexion `n`, à partir de 1 |

Nouvelle clé commune après un retour : HKDF-SHA256 de la clé commune d'origine, sel = aléa du PC suivi de l'aléa du téléphone, usage `depano-v1 reprise`. Les compteurs repartent de zéro. Un message chiffré reçu entre `retour` et l'aléa de l'autre appareil est ignoré.

Canal de données `actions` :

| Sens | Message |
|---|---|
| PC → téléphone | `{"t":"ecran","l":1920,"h":1200,"n":1,"total":2}` |
| Téléphone → PC | `{"t":"choisir","n":2}`, `{"t":"redemarrer"}`, `{"t":"sas"}` |

Les positions sont relatives au coin haut gauche de l'écran affiché.

Canal nommé local `Depano`, une ligne JSON par message, 4 Kio au plus :

| Sens | Message |
|---|---|
| Interface → service | `{"t":"code"}`, `{"t":"accepter","d":<numéro>}`, `{"t":"refuser","d":<numéro>}`, `{"t":"arreter"}` |
| Service → interface | `{"t":"etat","e":"…"}` avec `accueil`, `preparation`, `code` (`code`, `reste` en secondes), `demande` (`d`, `reste`), `encours`, `reconnexion`, `fin` (`motif`) |

Tubes entre service et agent, une ligne JSON par message, 64 Kio au plus : les messages de négociation, plus `sas`, `redemarrer`, `etat` (`encours`, `reconnexion`) et `fini` (`FinSeance`) de l'agent vers le service. La fermeture de l'entrée de l'agent lui demande de s'arrêter.

## Fichiers

| Fichier | Rôle |
|---|---|
| `serveur/src/seance.ts`, `index.ts` | Billets, absence tolérée, retour dans la salle |
| `src/Depano.Seance/LiaisonReprenable.cs` | Liaison vérifiée qui se rétablit seule |
| `src/Depano.Distance/SeanceReprenable.cs` | Enchaîne les connexions WebRTC d'une séance |
| `src/Depano.Windows/Capture/Ecrans.cs` | Liste des écrans |
| `src/Depano.Service/` | `Depano.Service.exe` : service, agent (`agent`), réglages (`regler`) |
| `src/Depano.Interface/` | `Depano.exe` : fenêtre du parent et bandeau |
| `essais/Installation/` | Scripts d'installation et de retrait, provisoires |
| `telephone/verification/`, `telephone/application/` | Reprise, choix de l'écran, menu Plus, légende des gestes |

---

### Task 1 : Retour dans la salle après une coupure

**Files:**
- Modify: `serveur/src/seance.ts`, `serveur/src/index.ts`
- Create: `src/Depano.Seance/LiaisonReprenable.cs`, `telephone/verification/src/main/kotlin/depano/verification/LiaisonReprenable.kt`
- Modify: `AttenteAidant.cs`, `LiaisonServeur.cs`, `LiaisonVerifiee.cs`, `CanalChiffre.cs`, `Negociation.cs`, et leurs équivalents Kotlin
- Test: `serveur/test/seance.test.ts`, `LiaisonReprenableTests.cs`, `LiaisonReprenableTest.kt`, `tests/vecteurs/seance.json`

**Interfaces:**
- Produces, avec les mêmes noms en Kotlin :
  - `interface ILiaisonPair : IAsyncDisposable` ; `Task Envoyer(MessageRecu m, CancellationToken arret)`, `Task<MessageRecu?> Recevoir(CancellationToken arret)` ; `null` quand la séance ne peut plus reprendre
  - `sealed class LiaisonReprenable : ILiaisonPair`, renvoyée par `AttenteAidant.Attendre` et par `Resultat.Verifiee` ; `Task Terminer()` envoie `{"t":"fin"}` puis ferme
  - `CanalChiffre.Renouveler(byte[] cleCommune, byte[] aleaPc, byte[] aleaAidant, bool cotePc)`
  - `Offre(string Sdp, int Numero)`, `Reponse(string Sdp, int Numero)`, `Candidat(string Texte, string? Mid, int Index, int Numero)`, `Reprendre()`

- [ ] **Étape 1 : écrire les tests du serveur.**

| Test | Attendu |
|---|---|
| `billets_apres_verification` | Deux billets différents, un par appareil ; aucun avant `verifie` |
| `retour_du_telephone`, `retour_du_pc` | Avec son billet : 101, puis `retour` des deux côtés |
| `billet_faux_absent_ou_de_l_autre_role` | 404, l'appareil présent reste relié |
| `retour_du_pc_sans_cle` | 401 |
| `ancienne_connexion_remplacee` | Retour avant la détection de la coupure : l'ancienne est fermée, `retour` est envoyé |
| `absence_de_90_secondes` | Salle effacée ; un retour avant ce délai annule l'effacement |
| `fin_demandee` | Salle effacée aussitôt, retour refusé avec 404 |
| `depart_avant_verification` | Comportement inchangé : le départ du PC termine tout |
| `duree_maximale_conservee` | Les retours ne repoussent pas la limite de 12 heures |

- [ ] **Étape 2 : constater l'échec**, puis adapter `Seance` et le Worker. L'état garde les empreintes SHA-256 des billets, pas les billets. `npm test` réussit.
- [ ] **Étape 3 : écrire les tests des deux liaisons.** La clé renouvelée s'ajoute aux vecteurs communs, calculée par `generer.mjs`.

| Test | Attendu |
|---|---|
| `cle_renouvelee` | Même valeur en C#, en Kotlin et dans les vecteurs |
| `reprise_transparente` | Coupure puis retour : un message envoyé après est reçu, dans les deux sens |
| `ancien_message_rejoue` | Un message chiffré d'avant la coupure, rejoué après, ferme la liaison |
| `message_entre_retour_et_alea` | Ignoré, la liaison reste ouverte |
| `essais_de_retour` | Un essai toutes les 2 secondes ; `Recevoir` renvoie `null` après 60 secondes sans succès |
| `retour_refuse` | 404 : `null` aussitôt, sans autre essai |
| `terminer_pendant_une_coupure` | Aucun essai de retour ensuite |
| `envoi_pendant_une_coupure` | `IOException` ; le message n'est pas envoyé plus tard |

- [ ] **Étape 4 : constater l'échec**, écrire les classes, puis vérifier avec `dotnet test tests/Depano.Seance.Tests`, `:verification:test` et `npm test`.
- [ ] **Étape 5 : enregistrer.** `git commit -m "Permet de rejoindre une séance après une coupure"`

### Task 2 : Nouvelle connexion pendant la séance

**Files:**
- Create: `src/Depano.Distance/SeanceReprenable.cs`
- Modify: `src/Depano.Distance/SeancePc.cs`, `telephone/application/src/main/kotlin/depano/application/SeanceTelephone.kt`, `essais/SeancePc/Program.cs`
- Test: `tests/Depano.Distance.Tests/SeanceReprenableTests.cs`, `telephone/verification/src/test/kotlin/depano/verification/RepriseTest.kt`

**Interfaces:**
- Consumes: `ILiaisonPair`, `Reprendre`
- Produces:
  - `sealed class SeanceReprenable(ILiaisonPair liaison, Func<ICaptureEcran> capture, ISortie sortie, TimeProvider horloge)` ; `Task<FinSeance> Executer(CancellationToken arret)` ; `event Action<bool>? Coupure`
  - `SeancePc` porte une seule connexion, numérotée. Sur `ConnexionPerdue`, elle n'envoie pas `Fin`.
  - Kotlin, sans Android : `class Reprise(horloge: () -> Long)`, qui décide entre continuer, demander `Reprendre` et terminer

- [ ] **Étape 1 : écrire les tests.** Le téléphone de test existant accepte plusieurs offres successives.

| Test | Attendu |
|---|---|
| `connexion_retablie` | Connexion coupée : nouvelle offre avec `n` = 2, image décodable en moins de 10 secondes |
| `reprendre_demande_par_le_telephone` | Nouvelle offre immédiate, sans attendre la détection par le PC |
| `messages_d_une_ancienne_connexion` | Réponse et candidats avec un ancien `n` ignorés |
| `touches_relachees_a_la_coupure` | Bouton gauche enfoncé : relâché avant la nouvelle connexion |
| `aucune_action_rejouee` | Actions faites pendant la coupure : aucune exécutée après la reprise |
| `abandon_apres_60_secondes` | `ConnexionPerdue`, compté depuis le début de la coupure ; une reprise réussie remet le compte à zéro |
| `premiere_connexion_impossible` | `ConnexionImpossible` dès le premier échec, sans reprise |
| `fin_pendant_la_coupure` | `Fin` reçu ou arrêt du PC : fin immédiate, sans nouvelle offre |
| `relais_redemande` | Des identifiants récents sont demandés avant chaque offre |

- [ ] **Étape 2 : constater l'échec**, écrire `SeanceReprenable` et adapter `SeancePc`. `dotnet test tests/Depano.Distance.Tests` réussit.
- [ ] **Étape 3 : adapter le téléphone.** `SeanceTelephone` garde la dernière image et l'état `Reconnexion`, crée un `PeerConnection` par offre et libère le précédent. Un changement de réseau signalé par `ConnectivityManager` envoie `Reprendre` sans attendre. STOP reste disponible pendant la coupure.
- [ ] **Étape 4 : mettre le serveur en ligne** avec `npm run deploy`, puis vérifier sur le téléphone avec `essais/SeancePc` : couper le Wi-Fi pendant une séance donne « Reconnexion… », puis l'image revient par le réseau mobile. Noter la durée.
- [ ] **Étape 5 : enregistrer.** `git commit -m "Reprend la séance après une coupure réseau"`

### Task 3 : Plusieurs écrans et redémarrage

**Files:**
- Create: `src/Depano.Windows/Capture/Ecrans.cs`
- Modify: `CaptureDxgi.cs`, `CaptureGdi.cs`, `CaptureEcran.cs`, `ActionDistante.cs`, `Injecteur.cs`, `FluxVideo.cs`, `SeancePc.cs`
- Test: `EcransTests.cs`, `CaptureTests.cs`, `ActionDistanteTests.cs`, `InjecteurTests.cs`, `SeancePcTests.cs`

**Interfaces:**
- Produces:
  - `static class Ecrans` ; `IReadOnlyList<Zone> Lister()`, écran principal en premier, puis de gauche à droite et de haut en bas
  - `ICaptureEcran.Choisir(int numero)`, `ICaptureEcran.Numero`, `ICaptureEcran.Total` ; numéros à partir de 1
  - `sealed record Choisir(int Numero) : ActionDistante`, `sealed record Redemarrer : ActionDistante`
  - `ISortie.Redemarrer()` ; `Injecteur.Origine { get; set; }`, ajoutée à chaque `Deplacer`

- [ ] **Étape 1 : écrire les tests.**

| Test | Attendu |
|---|---|
| `ordre_des_ecrans` | Principal en premier, même s'il est à droite |
| `ecran_a_gauche_du_principal` | Zone à `X = -1920` : un clic en (10, 10) arrive en (-1910, 10) |
| `choix_hors_limites` | 0, 3 sur 2 ou -1 : ignoré |
| `ecran_debranche` | L'écran affiché disparaît : retour au numéro 1, `ecran` annoncé avec le nouveau `total` |
| `changement_d_ecran` | `ecran` annoncé avant toute action, image clé en moins d'une seconde, touches relâchées |
| `messages_choisir_et_redemarrer` | Lus par `ActionDistante.Lire` ; `choisir` sans `n` est refusé |
| `action_visant_l_ancien_ecran` | Un déplacement reçu entre le choix et l'annonce de l'écran est ignoré |

- [ ] **Étape 2 : constater l'échec**, écrire le code, puis `dotnet test Depano.sln`.
- [ ] **Étape 3 : enregistrer.** `git commit -m "Gère plusieurs écrans et la demande de redémarrage"`

### Task 4 : Service, agent et canal local

**Files:**
- Create: `src/Depano.Service/` : `Program.cs`, `ServiceDepano.cs`, `Deroulement.cs`, `CanalLocal.cs`, `LiaisonAgent.cs`, `Agent.cs`, `Reglages.cs`, `Historique.cs`, `Reouverture.cs`
- Create: `essais/Installation/installer.ps1`, `desinstaller.ps1`
- Modify: `src/Depano.Windows/Session/LanceurAgent.cs` (second tube, de l'agent vers le service), `Depano.sln`
- Test: `tests/Depano.Service.Tests/`

**Interfaces:**
- Consumes: `AttenteAidant`, `LiaisonReprenable`, `SeanceReprenable`, `LanceurAgent`
- Produces:
  - `sealed record Reglages(Uri Serveur, string CleInstallation, MotDePasseAidant MotDePasse)` ; `Lire()`, `Ecrire()` dans `%ProgramData%\Depano\reglages.json`
  - `sealed class Deroulement` : états et transitions d'une séance, sans dépendance à Windows ; `Recevoir(DemandeInterface d)`, `event Action<EtatInterface> Change`, `InterfaceFermee()`, `SessionChangee()`
  - `sealed class LiaisonAgent(Stream lecture, Stream ecriture) : ILiaisonPair`, côté agent
  - `DemandeInterface` et `EtatInterface`, dans `src/Depano.Service/Messages/`, partagés avec l'interface

- [ ] **Étape 1 : écrire les tests de `Deroulement`**, avec une horloge, un serveur et un agent fictifs.

| Test | Attendu |
|---|---|
| `aucun_contact_sans_demande` | Aucune connexion au serveur avant `code` |
| `sequence_normale` | `preparation`, `code`, `demande`, `encours`, `fin` ; l'agent est lancé après `accepter` seulement |
| `sans_reponse_60_secondes` | `Fin` envoyé au téléphone, retour à `accueil`, agent jamais lancé |
| `refus` | Même issue, aussitôt |
| `accord_perime` | `accepter` avec le numéro d'une demande précédente : ignoré |
| `double_accord` | Un seul agent lancé |
| `telephone_parti_pendant_la_demande` | La demande disparaît de l'écran |
| `nouveau_code` | L'ancien code est abandonné avant d'en demander un autre |
| `interface_fermee` | Pendant `code`, `demande` ou `encours` : tout s'arrête |
| `agent_disparu` | `fin`, et le téléphone est prévenu |
| `session_changee` | `fin` ; le verrouillage ne change rien |
| `motifs_de_fin` | Un motif distinct par ligne du tableau « Erreurs » de la conception |

- [ ] **Étape 2 : constater l'échec**, puis écrire `Deroulement`.
- [ ] **Étape 3 : écrire les tests du canal local, des tubes et des fichiers.**

| Test | Attendu |
|---|---|
| `droits_du_canal` | Système : contrôle total ; utilisateur de la session affichée : lecture et écriture ; accès réseau refusé ; personne d'autre |
| `client_d_une_autre_session` | Déconnecté avant toute lecture |
| `canal_deja_cree_par_un_autre` | Le service refuse de démarrer son canal et le note |
| `message_trop_long_ou_illisible` | Client déconnecté, service toujours disponible |
| `deuxieme_interface` | Refusée tant que la première est reliée |
| `aller_retour_liaison_agent` | Chaque message de négociation est retrouvé à l'identique |
| `droits_des_reglages` | Système et administrateurs seulement, sans héritage |
| `reglages_absents_ou_abimes` | `fin` avec le motif « installation incomplète », sans arrêt du service |
| `historique` | 100 dernières demandes au plus : date, durée, issue, rien d'autre |

- [ ] **Étape 4 : constater l'échec**, puis écrire `CanalLocal`, `LiaisonAgent`, `Reglages` et `Historique`.
- [ ] **Étape 5 : écrire le service et l'agent.**
  - Démarrage automatique. `ConsoleDisconnect`, `SessionLogoff` et `ConsoleConnect` appellent `SessionChangee()` ; `SessionLock` est ignoré.
  - `sas` : `SendSAS(false)`, une fois par seconde au plus et seulement pendant une séance.
  - `redemarrer` : note la réouverture dans `%ProgramData%\Depano\reouverture`, termine la séance, puis redémarre Windows sans fermeture forcée des programmes.
  - À l'ouverture de session suivante, le service lance `Depano.exe` avec les droits de l'utilisateur (`WTSQueryUserToken`), une seule fois et dans les 24 heures. Il vérifie aussi ce point à son démarrage, si la session est déjà ouverte.
  - `regler`, lancé en administrateur, demande l'adresse du serveur, la clé et le mot de passe (10 caractères au minimum, saisi deux fois).
- [ ] **Étape 6 : écrire les scripts.** `installer.ps1` publie dans `%ProgramFiles%\Depano`, protège `%ProgramData%\Depano`, autorise Ctrl+Alt+Suppr par les services en notant le réglage d'origine, ajoute une règle de pare-feu entrante UDP limitée à `Depano.Service.exe`, crée le service et le raccourci « Dépano ». `desinstaller.ps1` retire tout et rétablit le réglage.
- [ ] **Étape 7 : vérifier.** `dotnet test Depano.sln` réussit. Après installation, `Get-NetTCPConnection` et `Get-NetUDPEndpoint` ne montrent aucun port ouvert par le service au repos.
- [ ] **Étape 8 : enregistrer.** `git commit -m "Ajoute le service, l'agent et le canal local"`

### Task 5 : Interface du parent

**Files:**
- Create: `src/Depano.Interface/` : `App.xaml`, `Fenetre.xaml`, `Bandeau.xaml`, `Modele.cs`, `ClientLocal.cs`
- Test: `tests/Depano.Interface.Tests/ModeleTests.cs`, `ClientLocalTests.cs`

**Interfaces:**
- Consumes: `DemandeInterface`, `EtatInterface`, canal `Depano`
- Produces: `sealed class Modele : INotifyPropertyChanged`, sans dépendance à WPF ; `sealed class ClientLocal`

- [ ] **Étape 1 : écrire les tests.**

| Test | Attendu |
|---|---|
| `code_affiche` | `482915` devient « 482 915 » ; « Encore valable 4 min 12 » décompte chaque seconde |
| `demande_affichee` | Texte exact de la conception ; « Refuser » a le focus, Entrée n'accepte pas |
| `messages_de_fin` | Un texte par motif, qui dit quoi faire |
| `service_absent` | « Dépano n'est pas prêt. Appelez votre aidant. » |
| `faux_service` | Canal dont le propriétaire n'est pas le compte système : refusé, rien n'est envoyé |
| `coupure` | Le bandeau affiche « Reconnexion… », « ARRÊTER » reste actif |

- [ ] **Étape 2 : constater l'échec**, puis écrire `Modele` et `ClientLocal`.
- [ ] **Étape 3 : écrire les fenêtres** selon les maquettes de la conception. Le code est demandé dès l'ouverture. La demande d'accord passe au premier plan. Le bandeau est centré en haut, déplaçable, sans bouton de fermeture, et ne prend jamais le focus (`WS_EX_NOACTIVATE`). Un second lancement ramène la fenêtre existante. Fermer la fenêtre pendant une séance demande confirmation.
- [ ] **Étape 4 : vérifier** à 100 % et à 150 % d'échelle, avec une capture de chaque écran, et au lecteur d'écran pour les boutons.
- [ ] **Étape 5 : enregistrer.** `git commit -m "Ajoute la fenêtre du parent et le bandeau"`

### Task 6 : Menu Plus et légende des gestes

**Files:**
- Create: `telephone/application/src/main/kotlin/depano/application/LegendeGestes.kt`, `MenuPlus.kt`
- Modify: `EcranSeance.kt`, `EcranConnexion.kt`, `SeanceTelephone.kt`, `telephone/verification/src/main/kotlin/depano/gestes/Gestes.kt`
- Test: `GestesTest.kt`, `telephone/application/src/androidTest/kotlin/depano/application/MenuPlusTest.kt`

**Interfaces:**
- Consumes: `ecran` avec `n` et `total`, `choisir`, `redemarrer`, `sas`
- Produces: `Gestes.choisirEcran(numero: Int)`, `Gestes.redemarrer()`, `Gestes.ctrlAltSuppr()` ; `@Composable fun LegendeGestes(fermer: () -> Unit)`

- [ ] **Étape 1 : écrire les tests.**

| Test | Attendu |
|---|---|
| `bouton_ecran` | Absent avec un seul écran ; « Écran 1/2 » passe au suivant, puis revient au premier |
| `nouvel_ecran` | Le zoom revient à 1, même si les deux écrans ont la même taille |
| `ctrl_alt_suppr` | Dans « Touches », envoie `sas` et relâche les touches maintenues |
| `redemarrer_confirme` | « Redémarrer le PC ? Il faudra un nouveau code. » ; rien n'est envoyé sans confirmation |
| `legende_ouverte_pendant_une_seance` | Un toucher sur la légende n'agit pas sur le PC |

- [ ] **Étape 2 : constater l'échec**, puis écrire le menu et la légende. La légende s'ouvre depuis « Plus » pendant une séance et depuis « Voir les gestes » sur l'écran de connexion. Chaque ligne montre un dessin du geste, le geste et son effet :

| Sur le téléphone | Sur le PC |
|---|---|
| Toucher | Clic |
| Toucher deux fois | Double-clic |
| Appui long | Clic droit |
| Appui long, puis glisser | Déplacer un élément |
| Glisser deux doigts | Faire défiler |
| Écarter deux doigts | Zoomer |
| Glisser un doigt | Se déplacer dans l'image zoomée |

- [ ] **Étape 3 : vérifier.** `:verification:test`, `:application:lintDebug` et `:application:connectedDebugAndroidTest` sur le téléphone : tout réussit.
- [ ] **Étape 4 : enregistrer.** `git commit -m "Ajoute le menu Plus et la légende des gestes"`

### Task 7 : Essais réels et bilan

**Files:**
- Create: `docs/essais/service-accord-reprise.md`
- Modify: `README.md`, `docs/essais/image-et-actions.md`

- [ ] **Étape 1 : installer** avec `essais/Installation/installer.ps1`, dans une console administrateur ; le mot de passe d'aidant est saisi à ce moment-là.
- [ ] **Étape 2 : essais réels.**

| Essai | Attendu |
|---|---|
| Ouvrir, dicter, accepter | Image sur le téléphone, bandeau sur le PC |
| Refuser, puis laisser passer 60 secondes | Message clair des deux côtés |
| Demande administrateur, écran verrouillé, Ctrl+Alt+Suppr | Visibles et utilisables pendant la séance |
| Wi-Fi coupé, réseau mobile actif | Reprise ; noter la durée |
| Aucun réseau pendant 30 secondes, puis pendant 90 | Reprise, puis fin des deux côtés |
| « ARRÊTER » sur le PC, STOP sur le téléphone | Fin des deux côtés, aucune touche enfoncée |
| Fermer la fenêtre du parent | Fin de la séance |
| Redémarrer depuis le téléphone | Dépano s'ouvre à l'ouverture de session, l'ancien code est refusé |
| Deux écrans, si un second est disponible | Changement d'écran, clics justes |
| Échelle de Windows à 150 % | Les clics tombent sous le doigt |
| Séance de 30 minutes | Pas de coupure ; noter la batterie et les données consommées |
| Vérification du mot de passe sur le téléphone | Noter la durée ; moins de 5 secondes |
| `desinstaller.ps1` | Service, fichiers, règle de pare-feu et réglage retirés |

- [ ] **Étape 3 : écrire le bilan**, mettre à jour le README, puis `git commit -m "Ajoute le bilan du service, de l'accord et de la reprise"`.

**Cette partie est concluante** si une séance complète se déroule sans console ni commande sur le PC, traverse une demande administrateur et reprend après un passage du Wi-Fi au mobile.

## Réservé à l'étape 4

- Installateur définitif, licences jointes et mises à jour.
- Changement du mot de passe d'aidant depuis le téléphone, et depuis le PC avec l'ancien.
- Présentation définitive des écrans et essai avec un parent.
