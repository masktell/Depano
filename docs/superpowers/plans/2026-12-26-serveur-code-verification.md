# Dépano, serveur, code et vérification mutuelle : plan de réalisation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Obtenir un code à 6 chiffres sur le PC, puis prouver à chaque appareil que l'autre connaît le code et le mot de passe d'aidant, à travers un serveur qui ne peut rien lire.

**Architecture:** Un Worker Cloudflare crée un Durable Object par code et transmet les messages entre deux WebSockets. Le PC (C#) et le téléphone (Kotlin) exécutent J-PAKE à travers lui, puis ouvrent un canal AES-GCM. Deux programmes en ligne de commande permettent l'essai réel ; l'application Android, le service Windows et WebRTC réutiliseront les bibliothèques à l'étape 3.

**Tech Stack:** TypeScript, Wrangler, Vitest 4.1 avec `@cloudflare/vitest-plugin` ; C# / .NET 10, BouncyCastle.Cryptography 2.7.0, xUnit ; Kotlin JVM (JDK 21, cible 17), bcprov-jdk18on 1.87, OkHttp, JUnit 5.

**Spec:** `docs/superpowers/specs/2026-12-26-aide-pc-windows-design.md` (étape 2 de « Ordre de réalisation »).

## Global Constraints

- Code : 6 chiffres, valable 5 minutes, une seule utilisation, annulé après 3 essais erronés.
- Mot de passe d'aidant : 10 caractères au minimum. Il ne quitte jamais le téléphone et n'apparaît ni dans un message, ni dans un journal, ni dans une ligne de commande.
- Le serveur est considéré comme non fiable : le PC compte lui-même les essais et la durée du code.
- Argon2id : 64 Mio, 3 passes, 4 voies, sel de 16 octets, sortie de 32 octets. Ces valeurs sont fixes et jamais négociées.
- J-PAKE : groupe `NIST_3072`, SHA-256, participants `depano-pc` et `depano-aidant`.
- Aucun algorithme cryptographique écrit pour le projet : Bouncy Castle ou bibliothèque standard.
- Offre gratuite de Cloudflare : Durable Object avec stockage SQLite, WebSockets en hibernation.
- Aucun secret dans le dépôt : `serveur/.dev.vars` est ignoré par Git.
- Documents, commentaires et messages de commit en français, décrivant seulement ce qui est fait.

## Review Focus

- Mot de passe avec accents, saisi sous deux formes Unicode différentes : accepté (tâche 2).
- Code expiré alors que le serveur prétend le contraire : le PC refuse (tâche 4).
- Téléphone qui se déconnecte au milieu de la vérification : un nouvel essai reste possible avec le même code (tâches 1 et 4).
- Message illisible, trop long ou reçu dans le désordre : refusé, sans arrêt du programme (tâches 1, 3 et 4).
- Clé partagée commençant par des octets nuls : même canal des deux côtés (tâche 3).

## Protocole

Messages JSON de 16 Kio au plus. Un message `pair` est transmis tel quel à l'autre appareil.

| Sens | Message | Effet |
|---|---|---|
| Serveur → PC | `{"t":"code","code":"482915","duree":300}` | Code attribué |
| Serveur → PC | `{"t":"arrivee"}` / `{"t":"depart"}` | Un téléphone arrive ou part |
| PC ↔ téléphone | `{"t":"pair","m":{…}}` | Vérification, puis messages chiffrés |
| PC → serveur | `{"t":"verifie"}` | Code consommé |
| PC ou téléphone → serveur | `{"t":"relais"}` | Demande d'identifiants, après `verifie` seulement |
| Serveur → les deux | `{"t":"relais","iceServers":[…]}` | Envoyé après `verifie`, puis à chaque demande |

Contenu de `m`, dans l'ordre :

1. PC : `{"e":"sel","sel":"<base64>","reste":3}`
2. Téléphone, puis PC : `{"e":"tour1",…}`
3. Téléphone, puis PC : `{"e":"tour2",…}`
4. Téléphone : `{"e":"tour3",…}`
5. PC : `{"e":"tour3",…}`, ou `{"e":"refus","reste":2}`
6. Ensuite : `{"e":"c","d":"<base64>"}`, chiffré

**Le téléphone confirme toujours en premier.** Le PC n'envoie sa confirmation qu'après avoir vérifié celle du téléphone : chaque mot de passe essayé est ainsi compté. Les grands entiers sont écrits en hexadécimal signé (`BigInteger.toString(16)`).

Secret de J-PAKE : hexadécimal minuscule de `HMAC-SHA256(clé dérivée, "depano-v1|" + code)`.

Fermetures par le serveur : `4003` autre appareil parti pour de bon, `4004` code expiré, `4005` message refusé.

## Fichiers

| Fichier | Rôle |
|---|---|
| `serveur/src/index.ts` | Adresses `/pc` et `/aidant/<code>`, clé d'installation, limite par adresse IP |
| `serveur/src/seance.ts` | Durable Object : un code, deux appareils |
| `serveur/src/relais.ts` | Identifiants TURN |
| `src/Depano.Seance/MotDePasseAidant.cs` | Sel et clé dérivée |
| `src/Depano.Seance/Verification.cs` | J-PAKE côté PC |
| `src/Depano.Seance/CanalChiffre.cs` | Messages chiffrés |
| `src/Depano.Seance/LiaisonServeur.cs` | WebSocket, règles du code, déroulement |
| `telephone/verification/` | Équivalent Kotlin, module JVM sans dépendance à Android |
| `tests/vecteurs/seance.json` | Valeurs communes aux tests C# et Kotlin |
| `essais/VerificationPc/`, `telephone/essai/` | Programmes d'essai en ligne de commande |

---

### Task 1 : Serveur de mise en relation

**Files:**
- Create: `serveur/package.json`, `serveur/wrangler.jsonc`, `serveur/tsconfig.json`, `serveur/vitest.config.ts`, `serveur/src/index.ts`, `serveur/src/seance.ts`, `serveur/src/relais.ts`
- Modify: `.gitignore` (`node_modules/`, `.wrangler/`, `.dev.vars`)
- Test: `serveur/test/seance.test.ts`, `serveur/test/relais.test.ts`

**Interfaces:**
- Produces: le protocole ci-dessus ;
  - `GET /pc`, en-tête `Authorization: Bearer <clé>` : `101`, `401` clé refusée, `429` trop de demandes
  - `GET /aidant/<6 chiffres>` : `101`, `404` code inconnu, expiré ou consommé, `409` téléphone déjà relié, `429` trop de demandes
  - `class Seance extends DurableObject<Env>` ; `reserver(): Promise<boolean>`, faux si le code est déjà pris
  - `identifiantsRelais(env: Env, chercher?: typeof fetch): Promise<IceServer[]>`

- [ ] **Étape 1 : préparer le projet** sur une branche `serveur-verification`. Dans `wrangler.jsonc` : classe `Seance` déclarée dans `new_sqlite_classes`, limite `LIMITE_IP` de 10 demandes par 60 secondes. Secrets : `CLE_INSTALLATION`, `TURN_KEY_ID`, `TURN_KEY_API_TOKEN`.
- [ ] **Étape 2 : écrire les tests.** Fonctions d'aide `ouvrirPc()` et `ouvrirAidant(code)`, qui renvoient le WebSocket et une fonction `suivant()`.

| Test | Attendu |
|---|---|
| `cle_absente_ou_fausse` | `401`, aucun code attribué |
| `code_attribue` | `code` correspond à `/^\d{6}$/`, `duree` vaut 300 |
| `code_inconnu` | `404` |
| `messages_transmis` | `pair` arrive identique dans les deux sens |
| `second_telephone` | `409` |
| `telephone_parti_avant_verification` | Le PC reçoit `depart`, un autre téléphone peut entrer |
| `onzieme_arrivee` | `404` : 10 arrivées au plus par code |
| `verifie_reserve_au_pc` | Envoyé par le téléphone : fermeture `4005` |
| `code_consomme` | Après `verifie`, une nouvelle arrivée reçoit `404` |
| `expiration` | `runDurableObjectAlarm` : fermeture `4004`, stockage vide |
| `pc_parti` | Le téléphone est fermé avec `4003`, stockage vide |
| `message_trop_long_ou_illisible` | Fermeture `4005` de l'expéditeur seulement |
| `relais_avant_verification` | Aucun identifiant envoyé, fermeture `4005` |
| `relais_apres_verification` | Les deux appareils reçoivent `iceServers` |
| `duree_des_identifiants` | Corps de la requête : `{"ttl":7200}` |
| `relais_non_configure_ou_en_panne` | `[{"urls":["stun:stun.cloudflare.com:3478"]}]` |

- [ ] **Étape 3 : constater l'échec.** `npm test` : échec, modules absents.
- [ ] **Étape 4 : écrire `seance.ts`.** Hibernation par `ctx.acceptWebSocket(ws, ["pc"])` ou `["aidant"]`. L'état est dans le stockage, pas en mémoire. Alarme à 5 minutes ; après `verifie`, alarme à 12 heures. Toute fin appelle `deleteAlarm()` et `deleteAll()`.
- [ ] **Étape 5 : écrire `index.ts`.** Code tiré par `crypto.getRandomValues` sans biais, 10 tirages au plus si `reserver()` renvoie faux. Clé comparée par `crypto.subtle.timingSafeEqual` sur les empreintes SHA-256. Limite appliquée à `CF-Connecting-IP`, sur les deux adresses.
- [ ] **Étape 6 : écrire `relais.ts`.** `POST https://rtc.live.cloudflare.com/v1/turn/keys/<id>/credentials/generate-ice-servers`.
- [ ] **Étape 7 : vérifier.** `npm test` et `npx tsc --noEmit` : tout réussit.
- [ ] **Étape 8 : enregistrer.** `git commit -m "Ajoute le serveur de mise en relation"`

### Task 2 : Mot de passe d'aidant

**Files:**
- Create: `src/Depano.Seance/Depano.Seance.csproj`, `src/Depano.Seance/MotDePasseAidant.cs`, `tests/Depano.Seance.Tests/Depano.Seance.Tests.csproj`
- Create: `telephone/` (Gradle avec wrapper), `telephone/verification/src/main/kotlin/depano/verification/MotDePasse.kt`
- Create: `tests/vecteurs/seance.json`
- Test: `MotDePasseAidantTests.cs`, `MotDePasseTest.kt`

**Interfaces:**
- Produces:
  - C# : `sealed record MotDePasseAidant(byte[] Sel, byte[] Cle)` ; `static MotDePasseAidant Creer(string motDePasse)` ; `static byte[] Deriver(string motDePasse, byte[] sel)` ; `string Secret(string code)`
  - Kotlin : `object MotDePasse { fun deriver(motDePasse: String, sel: ByteArray): ByteArray ; fun secret(cle: ByteArray, code: String): String }`

- [ ] **Étape 1 : écrire les tests C#.**

```csharp
[Fact]
public void Neuf_caracteres_refuses() =>
    Assert.Throws<ArgumentException>(() => MotDePasseAidant.Creer("123456789"));

[Fact]
public void Accent_compose_ou_decompose_donne_la_meme_cle()
{
    var sel = new byte[16];
    Assert.Equal(MotDePasseAidant.Deriver("ma cl\u00E9 secr\u00E8te", sel),
        MotDePasseAidant.Deriver("ma cle\u0301 secre\u0300te", sel));
}

[Fact]
public void Sel_different_a_chaque_creation() =>
    Assert.NotEqual(MotDePasseAidant.Creer("dix lettres").Sel, MotDePasseAidant.Creer("dix lettres").Sel);

[Fact]
public void Secret_depend_du_code()
{
    var m = MotDePasseAidant.Creer("dix lettres");
    Assert.NotEqual(m.Secret("482915"), m.Secret("482916"));
    Assert.Matches("^[0-9a-f]{64}$", m.Secret("482915"));
}
```

- [ ] **Étape 2 : constater l'échec**, puis écrire `MotDePasseAidant`. Normalisation NFC, puis UTF-8, puis Argon2id de Bouncy Castle (`Argon2BytesGenerator`, version 1.3).
- [ ] **Étape 3 : créer les vecteurs.** `seance.json` contient `motDePasse` (avec accents), `sel`, `cle`, `code`, `secret`. Un test C# vérifie que le code produit ces valeurs.
- [ ] **Étape 4 : écrire le test Kotlin** qui lit le même fichier et attend les mêmes valeurs, constater l'échec, puis écrire `MotDePasse.kt`.
- [ ] **Étape 5 : vérifier.** `dotnet test tests/Depano.Seance.Tests` et `telephone\gradlew.bat -p telephone :verification:test` : tout réussit.
- [ ] **Étape 6 : enregistrer.** `git commit -m "Ajoute la dérivation du mot de passe d'aidant"`

### Task 3 : Vérification J-PAKE et canal chiffré

**Files:**
- Create: `src/Depano.Seance/Verification.cs`, `src/Depano.Seance/CanalChiffre.cs`
- Create: `telephone/verification/src/main/kotlin/depano/verification/Verification.kt`, `CanalChiffre.kt`
- Modify: `tests/vecteurs/seance.json`
- Test: `VerificationTests.cs`, `CanalChiffreTests.cs`, `VerificationTest.kt`, `CanalChiffreTest.kt`

**Interfaces:**
- Consumes: `MotDePasseAidant.Secret`, `MotDePasse.secret`
- Produces, avec les mêmes noms en Kotlin (minuscule initiale pour les fonctions) :
  - `sealed class Verification(string moi, string autre, string secret)` ; `string Tour1()`, `void RecevoirTour1(string m)`, `string Tour2()`, `void RecevoirTour2(string m)`, `string Tour3()`, `void RecevoirTour3(string m)`, `byte[] CleCommune()`
  - `class VerificationException` : tout message invalide, hors d'ordre ou d'une clé différente
  - `sealed class CanalChiffre(byte[] cleCommune, bool cotePc)` ; `string Chiffrer(byte[] clair)`, `byte[] Dechiffrer(string base64)`

- [ ] **Étape 1 : écrire les tests** dans les deux langages.

| Test | Attendu |
|---|---|
| `meme_secret` | Les deux `CleCommune()` sont égales et font 384 octets |
| `secret_different` | `RecevoirTour3` lève `VerificationException` |
| `message_renvoye_a_son_auteur` | `VerificationException` |
| `champ_modifie_ou_absent` | `VerificationException` pour chaque tour |
| `tour_dans_le_desordre` | `VerificationException` |
| `cle_avant_confirmation` | `CleCommune()` lève `VerificationException` avant `RecevoirTour3` |
| `aller_retour` | Texte, texte vide et 10 000 octets retrouvés dans les deux sens |
| `message_rejoue_modifie_ou_saute` | `VerificationException` |
| `message_renvoye_par_le_meme_cote` | `VerificationException` |
| `vecteurs_du_canal` | Clé commune fixée, dont les 2 premiers octets sont nuls : mêmes messages chiffrés en C# et en Kotlin |

- [ ] **Étape 2 : constater l'échec.**
- [ ] **Étape 3 : écrire `Verification`** avec `JPakeParticipant` / `JPAKEParticipant`. La clé commune est l'entier de `CalculateKeyingMaterial`, non signé, gros-boutiste, complété à 384 octets.
- [ ] **Étape 4 : écrire `CanalChiffre`.** Deux clés de 32 octets par HKDF-SHA256, sel vide, `info` valant `depano-v1 pc>aidant` ou `depano-v1 aidant>pc`. AES-256-GCM, nonce de 12 octets : 4 octets nuls puis compteur sur 8 octets gros-boutiste, à partir de 0. Données associées : `depano-v1`. Sortie : texte chiffré suivi de l'étiquette de 16 octets. Le compteur n'est pas transmis ; après une erreur, le canal refuse tout.
- [ ] **Étape 5 : vérifier** avec les deux commandes de la tâche 2 : tout réussit.
- [ ] **Étape 6 : enregistrer.** `git commit -m "Ajoute la vérification mutuelle et le canal chiffré"`

### Task 4 : Déroulement entre les deux appareils

**Files:**
- Create: `src/Depano.Seance/LiaisonServeur.cs`, `src/Depano.Seance/AttenteAidant.cs`
- Create: `telephone/verification/src/main/kotlin/depano/verification/LiaisonAidant.kt`
- Create: `essais/VerificationPc/`, `telephone/essai/`
- Test: `AttenteAidantTests.cs`, `LiaisonAidantTest.kt`

**Interfaces:**
- Consumes: `Verification`, `CanalChiffre`, protocole de la tâche 1
- Produces:
  - `interface ILiaison : IAsyncDisposable { Task Envoyer(string message, CancellationToken arret); Task<string?> Recevoir(CancellationToken arret); }`, `null` signifiant « fermée »
  - `LiaisonServeur.Ouvrir(Uri serveur, string cleInstallation, CancellationToken arret)`, qui renvoie `Task<ILiaison>`
  - `class AttenteAidant(ILiaison liaison, MotDePasseAidant motDePasse, TimeProvider horloge)` ; `Task<LiaisonVerifiee> Attendre(Action<string> afficherCode, CancellationToken arret)`
  - `sealed record LiaisonVerifiee(ILiaison Liaison, CanalChiffre Canal)`
  - `class FinDuCodeException(MotifFin motif)` ; `enum MotifFin { Expire, TropDErreurs, CleRefusee, ServeurInjoignable }`
  - Kotlin : `suspend fun LiaisonAidant.connecter(serveur: String, code: String, motDePasse: String): Resultat` ; `Resultat` vaut `Verifiee(canal)`, `MotDePasseErrone(reste)`, `CodeInconnu`, `Occupe`, `TropDeDemandes`, `Injoignable`

- [ ] **Étape 1 : écrire les tests** avec une `LiaisonFictive` en mémoire et une horloge fictive (`FakeTimeProvider`).

| Test | Attendu |
|---|---|
| `verification_reussie` | `verifie` envoyé une fois, après la confirmation du téléphone ; un message chiffré passe dans les deux sens |
| `mot_de_passe_errone` | `refus` avec `reste` 2, puis 1 ; le bon mot de passe est ensuite accepté |
| `troisieme_erreur` | `TropDErreurs`, liaison fermée |
| `message_invalide_compte_comme_erreur` | `reste` diminue |
| `depart_avant_confirmation` | Aucun essai compté, l'arrivée suivante recommence au début |
| `code_expire_malgre_le_serveur` | Après 5 minutes sur l'horloge du PC : `Expire`, même si le serveur continue |
| `pas_de_confirmation_du_pc_sur_echec` | Aucun `tour3` envoyé par le PC après un mot de passe erroné |
| `faux_pc` (Kotlin) | Une confirmation invalide ne donne jamais `Verifiee` |

- [ ] **Étape 2 : constater l'échec**, puis écrire les classes. Le téléphone garde la liaison ouverte après `MotDePasseErrone`, pour un nouvel essai avec le même code. Chaque attente d'un message de l'autre appareil est limitée à 30 secondes.
- [ ] **Étape 3 : vérifier** avec les deux commandes de la tâche 2 : tout réussit.
- [ ] **Étape 4 : écrire les programmes d'essai.** Le mot de passe et la clé d'installation sont saisis au clavier, sans affichage. Après vérification, chaque programme envoie une phrase chiffrée et affiche celle qu'il reçoit.
- [ ] **Étape 5 : essai local.** `npx wrangler dev` dans `serveur/`, puis les deux programmes sur `ws://localhost:8787`. Attendu : « Vérification réussie » des deux côtés et les phrases accentuées intactes. Avec un mauvais mot de passe : « Encore 2 essais ».
- [ ] **Étape 6 : enregistrer.** `git commit -m "Relie le PC et le téléphone à travers le serveur"`

### Task 5 : Mise en ligne et bilan

**Files:**
- Create: `serveur/README.md`, `docs/essais/serveur-verification.md`

- [ ] **Étape 1 : mettre en ligne.** Le propriétaire du compte lance `npx wrangler login`. Puis `npx wrangler deploy`. Attendu : une adresse en `workers.dev`.
- [ ] **Étape 2 : définir la clé d'installation.** 32 octets aléatoires, en hexadécimal, enregistrés par `npx wrangler secret put CLE_INSTALLATION`. Le propriétaire conserve la clé dans son gestionnaire de mots de passe.
- [ ] **Étape 3 : activer le relais.** Le propriétaire crée une clé TURN dans le tableau de bord Cloudflare, puis enregistre `TURN_KEY_ID` et `TURN_KEY_API_TOKEN` de la même façon. Si une carte bancaire est exigée, le noter dans le bilan et laisser le relais non configuré.
- [ ] **Étape 4 : essais réels** à travers l'adresse `workers.dev`.

| Essai | Attendu |
|---|---|
| Bon code, bon mot de passe | Vérification réussie des deux côtés |
| Trois mauvais mots de passe | Code annulé, nouveau code nécessaire |
| Code déjà utilisé | Refusé |
| Code vieux de 5 minutes | Refusé |
| Mauvaise clé d'installation | Aucun code attribué |
| Le PC et le téléphone sur deux réseaux différents | Vérification réussie |
| Durée d'Argon2id | Mesurée sur le PC ; à mesurer sur un téléphone avec l'application Android |

- [ ] **Étape 5 : écrire le README** (mise en ligne, secrets, changement de clé) et le bilan des essais.
- [ ] **Étape 6 : enregistrer.** `git commit -m "Ajoute la mise en ligne du serveur et le bilan des essais"`

**L'étape est concluante** si les cinq premiers essais réussissent à travers le serveur en ligne.

## Réservé aux étapes suivantes

- Étape 3 : accord du parent sous 60 secondes, reprise après coupure réseau, protection de la négociation WebRTC par `CanalChiffre`, conservation du mot de passe par le service, application Android.
- Étape 4 : saisie du mot de passe et de la clé à l'installation, changement du mot de passe, écrans définitifs.
