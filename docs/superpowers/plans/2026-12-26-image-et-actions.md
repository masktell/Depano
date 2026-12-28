# Dépano, image et actions sur le téléphone : plan de réalisation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Depuis une application Android, rejoindre un PC avec son code, voir son écran et agir dessus, en Wi-Fi comme en 4G/5G.

**Architecture:** Le PC capture l'écran, l'encode en H.264 et l'envoie par WebRTC ; le téléphone renvoie les actions par un canal de données. La négociation WebRTC passe par `CanalChiffre`, donc le serveur ne peut ni la lire ni la modifier. Côté PC, un programme en ligne de commande lancé dans la session de l'utilisateur porte la séance ; le service Windows le remplacera à l'étape 3b.

**Tech Stack:** C# / .NET 10, SIPSorcery 10.x, Vortice.MediaFoundation 3.9.0 ; Kotlin, Jetpack Compose, `io.github.webrtc-sdk:android`, Android Gradle Plugin 9.x ; serveur existant.

**Spec:** `docs/superpowers/specs/2026-12-26-aide-pc-windows-design.md` (première partie de l'étape 3 de « Ordre de réalisation »).

## Global Constraints

- Android 10 (`minSdk 29`) ou plus récent ; Windows 10 (22H2) ou 11, 64 bits.
- La netteté passe avant la fluidité : 20 images par seconde au plus, débit de 300 kbit/s à 4 Mbit/s, résolution réduite en dernier recours.
- Quand l'écran ne change pas, presque rien n'est envoyé.
- Encodage H.264 par Media Foundation, matériel si possible, logiciel sinon.
- Actions par un canal de données fiable et ordonné.
- À chaque fin de séance, toutes les touches et tous les boutons enfoncés sont relâchés.
- Le mot de passe est saisi à chaque séance et n'est pas conservé sur le téléphone.
- L'adresse du serveur est lue dans `telephone/local.properties` (`depano.serveur`), hors du dépôt.
- SIPSorcery : licence BSD à 3 clauses, avec une restriction d'usage liée à Israël et aux territoires occupés. Le texte de la licence accompagne l'application.
- Documents, commentaires et messages de commit en français, décrivant seulement ce qui est fait.

## Review Focus

- Téléphone tourné ou image zoomée : le clic tombe sous le doigt (tâche 5).
- Écran immobile à l'arrivée du téléphone : l'image apparaît quand même (tâche 4).
- Séance arrêtée pendant l'écriture d'un long texte ou un glisser : tout s'arrête aussitôt (tâche 4).
- Changement de résolution ou de mise à l'échelle pendant la séance : l'image continue, les clics restent justes (tâches 2 et 4).
- Application mise en arrière-plan ou téléphone verrouillé : la séance se termine proprement (tâche 5).

## Messages

Dans `CanalChiffre`, en JSON, 11 Kio au plus en clair :

| Sens | Message |
|---|---|
| PC → téléphone | `{"k":"offre","sdp":"…"}` |
| Téléphone → PC | `{"k":"reponse","sdp":"…"}` |
| Les deux | `{"k":"candidat","c":"…","mid":"0","i":0}` |
| Les deux | `{"k":"fin"}` |

Dans le canal de données `actions` :

| Sens | Message |
|---|---|
| Téléphone → PC | Actions de `ActionDistante`, inchangées |
| PC → téléphone | `{"t":"ecran","l":1920,"h":1200}`, au début puis à chaque changement |

Les positions sont exprimées en pixels de l'écran du PC, même si la vidéo est réduite.

## Fichiers

| Fichier | Rôle |
|---|---|
| `src/Depano.Seance/LiaisonVerifiee.cs` | Négociation et identifiants du relais |
| `src/Depano.Windows/Video/EncodeurH264.cs` | Image de l'écran vers H.264 |
| `src/Depano.Windows/Video/DebitAdaptatif.cs` | Débit et cadence selon les pertes |
| `src/Depano.Windows/Entrees/Injecteur.cs` | Écriture de texte interruptible |
| `src/Depano.Windows/Capture/CaptureEcran.cs` | Retour périodique à DXGI |
| `src/Depano.Distance/SeancePc.cs` | Connexion WebRTC, vidéo et actions |
| `essais/SeancePc/` | Programme du PC, provisoire |
| `telephone/verification/` | Négociation, conversion des gestes |
| `telephone/application/` | Application Android |

---

### Task 1 : Négociation dans le canal chiffré

**Files:**
- Modify: `src/Depano.Seance/LiaisonVerifiee.cs`, `Messages.cs`, `LiaisonServeur.cs`, `CanalChiffre.cs`
- Modify: `telephone/verification/src/main/kotlin/depano/verification/LiaisonAidant.kt`
- Modify: `serveur/src/seance.ts`, `serveur/src/index.ts`
- Create: `src/Depano.Seance/Negociation.cs`, `telephone/verification/src/main/kotlin/depano/verification/Negociation.kt`
- Test: `NegociationTests.cs`, `NegociationTest.kt`, `serveur/test/seance.test.ts`

**Interfaces:**
- Produces, avec les mêmes noms en Kotlin :
  - `abstract record MessageRecu` ; dérivés `Offre(string Sdp)`, `Reponse(string Sdp)`, `Candidat(string Texte, string? Mid, int Index)`, `Fin()`, `Relais(IReadOnlyList<ServeurIce> Serveurs)`
  - `sealed record ServeurIce(string[] Urls, string? Utilisateur, string? MotDePasse)`
  - `LiaisonVerifiee` : `Task Envoyer(MessageRecu m, CancellationToken arret)`, `Task<MessageRecu?> Recevoir(CancellationToken arret)` ; `null` quand la liaison est fermée, quelle qu'en soit la raison
  - `LiaisonAidant.fermer()` ; `CanalChiffre : IDisposable`

- [ ] **Étape 1 : écrire les tests.**

| Test | Attendu |
|---|---|
| `aller_retour_de_chaque_message` | Chaque type est retrouvé à l'identique, en C# et en Kotlin |
| `relais_du_serveur` | Reçu en clair, il donne `Relais` ; une adresse autre que `stun:`, `turn:` ou `turns:` est écartée |
| `offre_en_clair_refusee` | Une `offre` hors du canal chiffré n'est jamais renvoyée |
| `message_chiffre_inconnu` | Ignoré ; un message non déchiffrable ferme la liaison |
| `message_de_plus_de_11_kio` | `ArgumentException` avant l'envoi, le canal reste utilisable |
| `fermeture_apres_12_heures` | `Recevoir` renvoie `null` |
| `aidant_ferme_pendant_la_ressaisie` | `fermer()` libère le code |
| `taille_controlee_apres_reecriture` (serveur) | 3 200 nombres `1e20` : fermeture `4005` |
| `limite_par_reseau_ipv6` (serveur) | Deux adresses du même /64 partagent la limite, deux /64 non |

- [ ] **Étape 2 : constater l'échec**, puis écrire les classes et adapter les deux programmes d'essai de vérification.
- [ ] **Étape 3 : vérifier.** `dotnet test tests/Depano.Seance.Tests`, `:verification:test` et `npm test` : tout réussit.
- [ ] **Étape 4 : enregistrer.** `git commit -m "Transmet la négociation dans le canal chiffré"`

### Task 2 : Encodage H.264

**Files:**
- Create: `src/Depano.Windows/Video/EncodeurH264.cs`
- Modify: `src/Depano.Windows/Depano.Windows.csproj` (`Vortice.MediaFoundation` 3.9.0)
- Test: `tests/Depano.Windows.Tests/Video/EncodeurH264Tests.cs`, `DecodeurDeTest.cs`

**Interfaces:**
- Consumes: `ImageEcran`
- Produces: `sealed class EncodeurH264 : IDisposable` ; constructeur `(int largeur, int hauteur, int debit, bool materiel = true)` ; `byte[] Encoder(ImageEcran image, bool imageCle)` au format Annexe B ; `int Debit { get; set; }` ; `string Nom { get; }`

- [ ] **Étape 1 : écrire les tests.** `DecodeurDeTest` s'appuie sur le décodeur H.264 de Media Foundation.

| Test | Attendu |
|---|---|
| `premiere_image_autonome` | Contient les unités 7, 8 et 5 |
| `images_suivantes_legeres` | Écran identique : unité 1, moins de 5 % de la première |
| `image_cle_demandee` | Contient de nouveau 7, 8 et 5 |
| `image_fidele` | Mire de quatre couleurs et texte : écart moyen inférieur à 8 sur 255 après décodage |
| `dimensions_impaires` | 1367 × 769 : encodé en 1366 × 768 |
| `une_image_entre_une_image_sort` | Chaque appel renvoie l'image fournie, sans retard |
| `debit_modifie_en_marche` | Le débit mesuré sur 3 secondes suit la consigne à 30 % près |
| `encodeur_logiciel` | Les mêmes tests avec `materiel: false` |

- [ ] **Étape 2 : constater l'échec**, puis écrire l'encodeur : profil « constrained baseline », faible latence, débit constant, aucune image B, conversion BGRA vers NV12. En cas d'échec du matériel, l'encodeur logiciel prend la suite.
- [ ] **Étape 3 : mesurer.** Image de 1920 × 1200 : moins de 50 ms par image avec l'encodeur retenu. Noter la durée et `Nom`.
- [ ] **Étape 4 : enregistrer.** `git commit -m "Ajoute l'encodage H.264 de l'écran"`

### Task 3 : Débit adaptatif

**Files:**
- Create: `src/Depano.Windows/Video/DebitAdaptatif.cs`
- Test: `tests/Depano.Windows.Tests/Video/DebitAdaptatifTests.cs`

**Interfaces:**
- Produces: `sealed class DebitAdaptatif` ; `void Rapport(double pertes, TimeSpan allerRetour)` ; `int Debit` ; `int ImagesParSeconde` ; `double Echelle`

- [ ] **Étape 1 : écrire les tests.**

| Test | Attendu |
|---|---|
| `depart` | 1,5 Mbit/s, 20 images par seconde, échelle 1 |
| `sans_perte` | +8 % par rapport, jamais plus de 4 Mbit/s |
| `pertes_entre_2_et_10_pour_cent` | Débit conservé |
| `pertes_au_dela_de_10_pour_cent` | Débit × 0,7, jamais moins de 300 kbit/s |
| `attente_qui_s_allonge` | Aller-retour au-delà du double du minimum observé, et de 300 ms : débit × 0,85 |
| `cadence_avant_resolution` | Sous 1 Mbit/s : 10 images par seconde ; sous 500 kbit/s : 5 |
| `resolution_en_dernier_recours` | À 300 kbit/s pendant 5 rapports : échelle 0,5 ; retour à 1 au-dessus de 800 kbit/s pendant 5 rapports |

- [ ] **Étape 2 : constater l'échec**, écrire la classe, vérifier.
- [ ] **Étape 3 : enregistrer.** `git commit -m "Adapte le débit à la connexion"`

### Task 4 : Séance WebRTC côté PC

**Files:**
- Create: `src/Depano.Distance/SeancePc.cs`, `src/Depano.Distance/Depano.Distance.csproj`, `essais/SeancePc/`
- Modify: `src/Depano.Windows/Entrees/Injecteur.cs`, `src/Depano.Windows/Capture/CaptureEcran.cs`
- Test: `tests/Depano.Distance.Tests/SeancePcTests.cs`, `InjecteurTests.cs`, `CaptureTests.cs`

**Interfaces:**
- Consumes: `LiaisonVerifiee`, `EncodeurH264`, `DebitAdaptatif`, `ICaptureEcran`, `ISortie`
- Produces:
  - `sealed class SeancePc(LiaisonVerifiee liaison, Func<ICaptureEcran> capture, ISortie sortie)` ; `Task<FinSeance> Executer(CancellationToken arret)`
  - `enum FinSeance { ArreteeParLeTelephone, ArreteeSurLePc, ConnexionPerdue, ConnexionImpossible }`
  - `Injecteur.Executer(ActionDistante a, CancellationToken arret)`

- [ ] **Étape 1 : écrire les tests.** Un second pair SIPSorcery joue le téléphone dans le même processus, avec une capture et une sortie fictives.

| Test | Attendu |
|---|---|
| `image_recue` | Une image décodable arrive en moins de 5 secondes, même si l'écran est immobile |
| `image_cle_sur_demande` | Une demande d'image clé en produit une en moins d'une seconde |
| `ecran_immobile` | Moins de 20 kbit/s de vidéo après 3 secondes |
| `actions_executees_dans_l_ordre` | 100 actions reçues dans l'ordre d'envoi |
| `taille_de_l_ecran_annoncee` | `ecran` envoyé au début et après un changement de taille ; la vidéo continue |
| `arret_pendant_un_long_texte` | 1 000 caractères en cours : plus rien d'écrit 200 ms après la fin |
| `touches_relachees` | Ctrl et bouton gauche enfoncés : relâchés à `fin`, à la perte de connexion et à l'arrêt du PC |
| `empreinte_modifiee` | Empreinte DTLS changée dans la réponse : `ConnexionImpossible`, aucune image ni action |
| `telephone_disparu` | `ConnexionPerdue` en moins de 15 secondes |
| `relais_impose` | Avec la politique `relay` et sans relais : `ConnexionImpossible` en moins de 20 secondes |
| `texte_interruptible` (`Injecteur`) | L'annulation arrête l'écriture après le caractère en cours |
| `retour_a_dxgi` (`CaptureEcran`) | Après un repli sur GDI, DXGI est retenté toutes les 5 secondes |

- [ ] **Étape 2 : constater l'échec**, puis écrire `SeancePc`. Le PC fait l'offre : une piste vidéo H.264 en envoi seul (`42e01f`, `packetization-mode=1`) et le canal `actions`. Capture et actions ont chacune leur fil, rattaché au bureau actif. Les rapports de réception alimentent `DebitAdaptatif`.
- [ ] **Étape 3 : écrire `essais/SeancePc`.** Il reprend la saisie de `VerificationPc`, demande au clavier l'accord avant de lancer la séance, puis affiche l'encodeur, le débit, la cadence et le type de liaison (directe ou relais). Entrée arrête la séance.
- [ ] **Étape 4 : vérifier.** `dotnet test Depano.sln` : tout réussit.
- [ ] **Étape 5 : enregistrer.** `git commit -m "Ajoute la séance WebRTC côté PC"`

### Task 5 : Application Android

**Files:**
- Create: `telephone/application/` : `MainActivity.kt`, `EcranConnexion.kt`, `EcranSeance.kt`, `SeanceTelephone.kt`, `SeanceViewModel.kt`, `AndroidManifest.xml`
- Create: `telephone/verification/src/main/kotlin/depano/gestes/Vue.kt`, `Gestes.kt`
- Test: `VueTest.kt`, `GestesTest.kt`, `telephone/application/src/androidTest/…/ConnexionTest.kt`

**Interfaces:**
- Consumes: `LiaisonAidant`, `MessageRecu`
- Produces:
  - `class Vue(largeurVue, hauteurVue, largeurEcran, hauteurEcran)` ; `versEcran(x: Float, y: Float): Position?`, `zoomer(facteur, x, y)`, `glisser(dx, dy)`
  - `class Gestes(vue: Vue, envoyer: (String) -> Unit)` : gestes reconnus vers messages `ActionDistante`
  - `class SeanceTelephone` : connexion WebRTC, état observable, `fermer()`

- [ ] **Étape 1 : écrire les tests** de `Vue` et `Gestes`, sans Android.

| Test | Attendu |
|---|---|
| `coins_de_l_ecran` | Les quatre coins de l'image donnent les quatre coins du PC, en portrait et en paysage |
| `bandes_noires` | Un toucher hors de l'image n'envoie rien |
| `zoom_et_deplacement` | Zoom de 1 à 6 ; le point sous le doigt ne change pas ; l'image ne sort pas de la vue |
| `toucher`, `toucher_deux_fois`, `appui_long` | Clic gauche, double-clic, clic droit |
| `appui_long_puis_glisser` | Bouton gauche enfoncé, déplacements, puis relâché |
| `glisser_un_doigt` | Déplace la vue zoomée, sans action sur le PC |
| `glisser_deux_doigts` | Molette, par crans de 120 |
| `touche_maintenue` | Ctrl reste enfoncée jusqu'à la touche suivante, puis est relâchée |
| `texte_du_clavier` | « Été à 10 € » envoyé tel quel, en messages de 1 000 caractères au plus |

- [ ] **Étape 2 : constater l'échec**, écrire les deux classes, vérifier.
- [ ] **Étape 3 : écrire l'écran de connexion** de la conception : code, mot de passe, « Se connecter ». Un message clair par `Resultat` :

| Résultat | Message |
|---|---|
| `MotDePasseErrone(2)` | Mot de passe erroné. Encore 2 essais. |
| `MotDePasseErrone(0)`, `CodeInconnu` | Ce code n'est plus valable. Demandez un nouveau code. |
| `Occupe` | Un autre téléphone utilise ce code. |
| `TropDeDemandes` | Trop d'essais. Attendez une minute. |
| `Injoignable` | Connexion impossible. Vérifiez votre réseau. |
| `PcNonReconnu` | Ce PC n'a pas pu être vérifié. N'allez pas plus loin. |

- [ ] **Étape 4 : écrire l'écran de séance** : vidéo, Clavier, Touches, STOP. La rotation ne coupe pas la séance. L'écran du téléphone reste allumé. Passer en arrière-plan plus de 30 secondes envoie `fin`.
- [ ] **Étape 5 : vérifier.** `:verification:test`, `:application:lintDebug` et `:application:connectedDebugAndroidTest` sur l'émulateur : tout réussit. Puis une séance complète entre l'émulateur et `essais/SeancePc`.
- [ ] **Étape 6 : enregistrer.** `git commit -m "Ajoute l'application Android de l'aidant"`

### Task 6 : Relais, essais réels et bilan

**Files:**
- Create: `docs/essais/image-et-actions.md`
- Modify: `README.md`, `serveur/README.md`

- [ ] **Étape 1 : mettre le serveur à jour** avec `npm run deploy`.
- [ ] **Étape 2 : activer le relais.** Le propriétaire du compte crée la clé TURN dans le tableau de bord Cloudflare. Si une carte bancaire est exigée, le noter et poursuivre sans relais.
- [ ] **Étape 3 : installer l'application** sur le téléphone, par câble USB avec le débogage activé.
- [ ] **Étape 4 : essais réels.**

| Essai | Attendu |
|---|---|
| Même Wi-Fi | Image nette en moins de 5 secondes, liaison directe |
| Téléphone en 4G/5G | Séance établie ; noter si elle est directe ou relayée |
| Relais imposé | Séance établie par le relais |
| Lire un texte de taille normale, zoomé | Lisible |
| Ouvrir un menu, double-cliquer, glisser un fichier, défiler | Chaque geste fait ce qui est prévu |
| Écrire « Été à 10 €, ça va ? » | Texte identique |
| Tourner le téléphone, échelle de Windows à 150 % | Les clics tombent sous le doigt |
| STOP, puis arrêt depuis le PC | Fin des deux côtés, aucune touche enfoncée |
| Séance de 30 minutes | Pas de coupure ; noter la batterie et les données consommées |
| Vérification du mot de passe sur le téléphone | Noter la durée ; moins de 5 secondes |

- [ ] **Étape 5 : écrire le bilan**, mettre à jour l'état du projet dans le README, puis `git commit -m "Ajoute le bilan de l'image et des actions"`.

**Cette partie est concluante** si les essais en Wi-Fi et en 4G/5G réussissent, avec des clics justes.

## Réservé à l'étape 3b

- Service Windows, agent système et canal local ; demandes administrateur et écran verrouillé pendant une séance.
- Interface du parent : code, accord sous 60 secondes, bandeau d'arrêt.
- Conservation du mot de passe d'aidant sur le PC.
- Reprise pendant 60 secondes après une coupure ou un passage du Wi-Fi au mobile.
- Choix entre plusieurs écrans, redémarrage du PC depuis le téléphone.
