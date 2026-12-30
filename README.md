<img src="docs/images/logo.png" alt="Logo de Dépano" width="96">

# Dépano

Dépano permet de dépanner le PC Windows ou Linux, ou le téléphone Android, de ses parents depuis son propre téléphone Android : on voit leur écran et on agit à leur place, pendant qu'ils sont au téléphone.

Le parent ouvre **Dépano C** : sur un PC Windows, un simple fichier à lancer, sans installation ; sur un PC Linux ou un téléphone, une application. Il dicte un code à 6 chiffres, puis accepte. C'est tout ce qu'il a à faire. L'aidant utilise **Dépano S** sur son téléphone.

## Télécharger

| Pour qui | Appareil | Fichier |
|---|---|---|
| L'aidant | Téléphone Android | [**Depano-S.apk**](https://github.com/masktell/Depano/releases/latest/download/Depano-S.apk) |
| La personne aidée | PC Windows | [**Depano-C.exe**](https://github.com/masktell/Depano/releases/latest/download/Depano-C.exe) |
| La personne aidée | PC Linux : Ubuntu 24.04, Debian 12 ou 13 | [**Depano-C-Linux.deb**](https://github.com/masktell/Depano/releases/latest/download/Depano-C-Linux.deb) |
| La personne aidée | Téléphone Android | [**Depano-C.apk**](https://github.com/masktell/Depano/releases/latest/download/Depano-C.apk) |

L'aidant commence par [préparer son serveur et son mot de passe](#première-utilisation-par-un-aidant).

### Installer une application sur un téléphone Android

Les applications ne viennent pas du Play Store : le téléphone demande donc confirmation.

1. Sur le téléphone, appuyez sur le fichier `.apk` ci-dessus. Si le navigateur demande s'il faut le télécharger quand même, acceptez.
2. Quand le téléchargement est fini, appuyez sur **Ouvrir**.
3. Le téléphone dit qu'il ne peut pas installer d'applications inconnues. Appuyez sur **Paramètres**, puis sur l'interrupteur, puis revenez en arrière.
4. Appuyez sur **Installer**.

Si Play Protect propose d'analyser l'application, appuyez sur **Analyser l'appli**, puis sur **Installer**. Il n'y a rien à couper.

**Seulement si l'installation est refusée**, coupez la protection qui bloque, installez, puis remettez-la :

- **Play Protect** : ouvrez le **Play Store**, appuyez sur votre photo, puis sur **Play Protect**, puis sur la roue dentée. Coupez l'analyse et choisissez **Suspendre** : elle se réactive seule le lendemain. Le téléphone demande votre code ou votre empreinte.
- **Sur un téléphone Samsung** : ouvrez **Paramètres**, puis **Sécurité et confidentialité**, puis **Bloqueur automatique**, et désactivez-le.

Pour permettre à l'aidant de toucher l'écran, les boutons de Dépano C ouvrent chaque réglage au bon endroit, selon le téléphone. Elle coupe cet accès à la fin de chaque aide. Son bouton **Réactivation des protections** mène à ce qui a été coupé pendant l'installation.

### Installer Dépano C sur un PC Linux

1. Téléchargez `Depano-C-Linux.deb`, puis ouvrez-le d'un double-clic : la logithèque s'affiche. Cliquez sur **Installer**, confirmez, puis tapez le mot de passe de l'ordinateur.
2. Ouvrez **Dépano C** depuis la liste des applications.

Si la logithèque ne s'ouvre pas, tapez dans un terminal, depuis le dossier du fichier : `sudo apt install ./Depano-C-Linux.deb`.

À la première aide, après **Oui, accepter**, le bureau pose lui-même une question : choisissez l'écran, activez **Autoriser l'interaction à distance**, puis cliquez sur **Partager**. Ubuntu 24.04 et Debian 13 ne la reposent pas aux aides suivantes ; Debian 12 la repose à chaque aide. Les demandes de mot de passe d'administrateur ne sont pas cachées à l'aidant.

### Mettre à jour

À l'ouverture, chaque programme cherche s'il existe une version plus récente. Si c'est le cas, un bandeau orange s'affiche en haut, avec un bouton **Télécharger**. Les réglages et le mot de passe sont gardés.

- **Dépano C sur Android** télécharge la nouvelle version. Si l'installation est refusée, et seulement dans ce cas, le bouton **L'installation a été refusée** mène aux protections à couper. À sa première ouverture, la nouvelle version propose de les remettre. Selon le téléphone, les paramètres restreints sont de nouveau bloqués : l'activation est alors à refaire à la prochaine aide.
- **Dépano C sur un PC Windows** : lancez le nouveau fichier à la place de l'ancien.
- **Dépano C sur un PC Linux** : fermez Dépano C, puis installez le nouveau fichier comme la première fois.

### Guides à imprimer

Pour la personne aidée : que faire dans chaque situation, avec les écrans.

- [Téléphone Galaxy A52s (Android 14)](docs/guides/guide-galaxy-a52s.pdf)
- [Téléphone Galaxy S23 (Android 17)](docs/guides/guide-galaxy-s23.pdf)
- [Ordinateur Windows](docs/guides/guide-ordinateur.pdf)
- [Ordinateur Linux](docs/guides/guide-ordinateur-linux.pdf)

## Où en est le projet

| Étape | Contenu | État |
|---|---|---|
| 1 | Voir et accepter une demande administrateur depuis le téléphone | Terminée, [essais réussis](docs/essais/demandes-administrateur.md) |
| 2 | Serveur, code à 6 chiffres, vérification entre les deux appareils | Terminée, [essais réussis](docs/essais/serveur-verification.md) à travers le serveur en ligne |
| 3 | Image de l'écran, souris, clavier, application Android | En cours, [premiers essais réussis](docs/essais/image-et-actions.md) |
| 4 | Exe à lancer sans installation, passage en administrateur, écrans définitifs | En cours |
| 5 | Dépano C pour Android : aider un proche sur son téléphone | En cours, [fonctionnement](docs/superpowers/specs/2026-12-28-telephone-proche-design.md) |

## Les trois éléments, et où ils se trouvent

| Élément | Où il se trouve « physiquement » | À quoi il sert |
|---|---|---|
| 💻 **Dépano C** | Un fichier, `Depano-C.exe`, sur le **PC Windows des parents**, ou une application sur leur **PC Linux** ou leur **téléphone Android** | Affiche le code, demande l'accord, envoie l'image de l'écran |
| 📱 **Dépano S** | Une application, sur le **téléphone de l'aidant** | Affiche l'écran de l'appareil aidé, envoie la souris, le toucher et le clavier |
| ☁️ **Le serveur de signalisation** | Sur internet, dans les **centres de données de Cloudflare**, sur le compte gratuit de l'aidant | Met les deux appareils en relation grâce au code |

Le serveur de signalisation est un standard téléphonique : il met en relation, puis il ne participe plus à la conversation. L'écran du PC ne passe par lui que si les deux appareils ne peuvent pas se joindre directement, et il ne peut pas le lire.

```mermaid
flowchart TB
    subgraph cf["☁️ SUR INTERNET : chez Cloudflare, compte de l'aidant"]
        SERVEUR["Serveur de signalisation"]
    end
    subgraph maison["🏠 CHEZ LES PARENTS"]
        PC["💻 PC Windows<br/>Depano-C.exe"]
    end
    subgraph aidant["📍 LÀ OÙ SE TROUVE L'AIDANT"]
        TEL["📱 Téléphone Android<br/>Dépano S"]
    end

    PC <-->|"1 · demande un code"| SERVEUR
    TEL <-->|"2 · donne ce code"| SERVEUR
    PC <==>|"3 · écran, souris et clavier, en direct"| TEL
```

- **Flèches fines (1 et 2) :** la mise en relation, par le serveur.
- **Flèche épaisse (3) :** le dépannage, directement entre les deux appareils. Si un VPN, une box ou un réseau mobile empêche cette liaison directe, Dépano passe seul par le serveur, sans rien demander à personne. Il le fait aussi en pleine séance, après une dizaine de secondes d'image figée. Le serveur ne peut pas lire ce qu'il transporte. L'offre gratuite de Cloudflare permet environ 8 heures par jour de cette façon ; la liaison directe n'est pas limitée.

Il n'y a rien à ouvrir ni à régler sur la box des parents : le PC et le téléphone appellent toujours le serveur eux-mêmes.

### Où est rangée chaque information

| Information | Où elle se trouve | Combien de temps |
|---|---|---|
| Code à 6 chiffres | Sur l'appareil aidé et sur le serveur | 5 minutes au plus, et une seule utilisation |
| Mot de passe d'aidant | Dans la tête de l'aidant. Il n'est écrit nulle part | |
| Empreinte du mot de passe, qui permet de le vérifier sans le connaître | Sur l'appareil aidé : dans `%LOCALAPPDATA%\Depano\aidant.json` sous Windows, dans `~/.local/share/Depano/aidant.json` sous Linux, dans les données de Dépano C sur un téléphone | Jusqu'à ce que l'aidant le change |
| Adresse du serveur | Dans les réglages de Dépano S et de Dépano C | Jusqu'à ce qu'elle soit modifiée |
| Image de l'écran | Nulle part : elle est affichée, jamais enregistrée | |

### Les mots de Cloudflare

Le serveur de signalisation est fait de deux parties, visibles sous ces noms chez Cloudflare :

| Nom chez Cloudflare | En clair |
|---|---|
| **Worker** `depano` | L'accueil : il donne un code au PC et dirige le téléphone vers le bon PC. Il limite les demandes répétées et ne garde rien |
| **Durable Object** `Seance` | La ligne ouverte pour un code : elle relie un PC et un téléphone et transmet leurs messages, sans pouvoir lire ceux qui sont chiffrés |

Pour les voir : [dash.cloudflare.com](https://dash.cloudflare.com), puis **Workers & Pages**, puis **depano**. On y trouve le nombre de demandes, les erreurs et les mises en ligne. L'installation est décrite dans [serveur/README.md](serveur/README.md).

## Une séance, pas à pas

```mermaid
sequenceDiagram
    autonumber
    actor P as Parent
    participant PC as 💻 PC des parents
    participant S as ☁️ Serveur (Cloudflare)
    participant T as 📱 Téléphone
    actor A as Aidant

    rect rgba(80, 140, 220, 0.12)
    Note over P,A: Obtenir un code
    P->>PC: Ouvre Dépano C
    PC->>S: Je voudrais un code
    S-->>PC: Ton code est 482915, valable 5 minutes
    PC-->>P: Affiche 482 915
    P->>A: Dicte le code de vive voix
    end

    rect rgba(80, 180, 120, 0.12)
    Note over P,A: Se rejoindre
    A->>T: Saisit le code et le mot de passe d'aidant
    T->>S: Je cherche le PC du code 482915
    S-->>PC: Un téléphone est arrivé
    end

    rect rgba(230, 160, 60, 0.12)
    Note over P,A: Se vérifier, sans jamais envoyer le mot de passe
    PC->>T: De quoi faire le calcul, et le nombre d'essais restants
    T->>PC: Voici la preuve que je connais le mot de passe
    PC->>T: Voici la mienne
    PC->>S: Vérifié : le code ne peut plus servir
    end

    rect rgba(150, 110, 210, 0.12)
    Note over P,A: Dépanner
    PC-->>P: Acceptez-vous l'aide ?
    P->>PC: Accepte
    PC->>T: Écran, en direct
    T->>PC: Souris et clavier, en direct
    end
```

Pendant la vérification, les messages entre le PC et le téléphone passent par le serveur, qui les transmet sans les modifier. Une fois la liaison directe établie, l'écran, la souris et le clavier ne passent plus par lui. Sans liaison directe, il les transporte chiffrés de bout en bout, sans pouvoir les lire.

### Et si quelque chose ne va pas ?

```mermaid
flowchart TD
    A["Le téléphone donne un code"] --> B{"Le code existe<br/>et n'a pas servi ?"}
    B -->|Non| R1["Refusé"]
    B -->|Oui| C{"Mot de passe<br/>correct ?"}
    C -->|Oui| OK["Vérifié : le code est consommé"]
    C -->|Non| D{"3e erreur ?"}
    D -->|Non| C
    D -->|Oui| R2["Code annulé :<br/>il en faut un nouveau"]
    E["5 minutes passées"] --> R2
```

## Les deux secrets

| Secret | Qui le connaît | À quoi il sert |
|---|---|---|
| **Code à 6 chiffres** | Le parent, l'aidant et le serveur | Trouver le bon PC. Il change à chaque fois |
| **Mot de passe d'aidant** | L'aidant seul. Le PC n'en garde qu'une empreinte | Prouver que c'est bien l'aidant. Un faux dépanneur qui obtient le code reste bloqué |

Le serveur connaît le code, mais jamais le mot de passe. Même piraté, il ne pourrait ni se faire passer pour l'aidant, ni lire les messages chiffrés.

Les noms techniques : J-PAKE pour la vérification mutuelle, Argon2id pour l'empreinte du mot de passe, AES-GCM pour le chiffrement. Ils viennent de bibliothèques reconnues.

## Première utilisation par un aidant

Chaque aidant a son propre serveur, gratuit, et son propre mot de passe. Les deux applications sont les mêmes pour tous.

1. Dans **Dépano S**, « Mon serveur » crée le serveur de signalisation sur le compte Cloudflare de l'aidant, ou enregistre l'adresse complète (`https://…`) d'un serveur existant, qui fait fonctionner le programme de `serveur/`.
2. Dans **Dépano C**, à la première ouverture, l'aidant saisit cette adresse et choisit son mot de passe.

Dépano C les garde sur cet appareil ; sur un PC, pour cet utilisateur seulement. Dépano S demande le mot de passe à chaque séance.

## Nouvelles versions

À l'ouverture, Dépano S et Dépano C regardent sur GitHub si une version plus récente est publiée, et proposent alors de la télécharger. Rien ne s'installe tout seul.

## Les dossiers

| Dossier | Contenu |
|---|---|
| `serveur/` | Le serveur de signalisation, à installer chez Cloudflare (TypeScript) |
| `src/Depano.Seance/` | Code, vérification et chiffrement côté PC (C#) |
| `src/Depano.Commun/` | Actions, coordonnées et réglage du débit, communs à Windows et Linux (C#) |
| `src/Depano.Windows/` | Capture de l'écran, souris et clavier sous Windows (C#) |
| `src/Depano.Linux/` | Capture de l'écran, souris et clavier sous Linux, avec Wayland ou X11 (C#) |
| `src/Depano.Distance/` | Séance à distance côté PC : image envoyée, actions reçues (C#) |
| `src/Depano.Conduite/` | Déroulement d'une séance, passage en administrateur, réglages de l'aidant (C#) |
| `src/Depano.Interface/` | Dépano C pour Windows : fenêtre du parent et bandeau (C#) |
| `src/Depano.InterfaceLinux/` | Dépano C pour Linux : les mêmes écrans, avec Avalonia (C#) |
| `outils/` | Préparation de `Depano-C.exe` et de `Depano-C-Linux.deb` |
| `telephone/application/` | Dépano S, application Android de l'aidant (Kotlin) |
| `telephone/proche/` | Dépano C, application Android de la personne aidée (Kotlin) |
| `telephone/commun/` | Couleurs, logo et champ de mot de passe des deux applications (Kotlin) |
| `telephone/verification/` | Vérification, chiffrement et gestes côté téléphone (Kotlin) |
| `telephone/salle/` | Décor 3D et main affichés sur le téléphone (Blender), avec les [données utilisées](telephone/salle/LICENCES.md) |
| `essais/`, `telephone/essai/` | Programmes d'essai, provisoires |
| `tests/` | Tests automatiques et valeurs de référence communes |
| `docs/` | Conception, plans et bilans d'essais |

## Lancer les tests

```powershell
dotnet test Depano.sln
npm --prefix serveur install
npm --prefix serveur test
telephone\gradlew.bat -p telephone :verification:test :proche:testDebugUnitTest
```

Il faut .NET 10, Node.js et un JDK 21.
