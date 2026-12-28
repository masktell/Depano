# Dépano : aide à distance familiale pour PC Windows

## But

Permettre à l'aidant de dépanner le PC Windows de ses parents depuis son téléphone Android, en prenant entièrement la main. Les parents ne savent pas faire les manipulations eux-mêmes : leur rôle se limite à dicter un code et à accepter.

L'aide au téléphone Android des parents fera l'objet d'une conception séparée, à venir.

### Objectifs

- L'aidant peut faire tout ce qu'il ferait assis devant le PC, y compris répondre aux demandes administrateur et agir sur l'écran verrouillé.
- Les parents n'ont que trois gestes à faire : ouvrir l'application, dicter le code, accepter.
- Personne ne peut prendre la main sans le code du moment, le mot de passe d'aidant et l'accord du parent.
- Aucun serveur à entretenir et aucun coût pour un usage familial.

### Hors périmètre

- Transfert de fichiers, son, enregistrement de la séance.
- Accès sans la présence d'un parent.
- iPhone, Mac et Linux.

### Ce qui serait un échec

- Un parent bloqué devant un écran qu'il ne comprend pas.
- Un accès possible en dehors d'une séance acceptée.
- Une prise en main qui s'interrompt à la première demande administrateur.

## Contexte d'utilisation

- Un parent est présent et en appel vocal avec l'aidant pendant toute la séance.
- L'aidant installe lui-même l'application sur chaque PC, une fois, sur place.
- L'aidant peut changer de téléphone : rien n'est associé à un appareil précis.
- PC sous Windows 10 (22H2) ou 11, 64 bits. Téléphone de l'aidant sous Android 10 ou plus récent.

## Déroulement d'une séance

1. Le parent ouvre l'application. Elle affiche un code à 6 chiffres.
2. L'aidant saisit le code et son mot de passe sur son téléphone.
3. Le PC et le téléphone vérifient mutuellement qu'ils connaissent le code et le mot de passe.
4. Le parent voit la demande et accepte.
5. L'écran du PC apparaît sur le téléphone.
6. La séance s'arrête dès que l'un des deux appuie sur « Arrêter ».

### Règles

- **Code :** valable 5 minutes, utilisable une seule fois, annulé après 3 essais erronés. Un nouveau code s'obtient d'un seul bouton.
- **Accord du parent :** sans réponse sous 60 secondes, la demande est refusée.
- **Coupure réseau :** le téléphone et le PC tentent de rétablir la séance pendant 60 secondes, sans nouveau code. Au-delà, la séance est terminée.
- **Redémarrage, déconnexion ou changement de session Windows :** la séance est terminée et un nouveau code est nécessaire. Quand le redémarrage est lancé depuis l'application de l'aidant, l'application du PC s'ouvre d'elle-même à la prochaine ouverture de session.
- **Verrouillage du PC :** la séance continue.
- **Une seule séance à la fois** par PC.

## Écrans

### PC des parents

```
┌─ Dépano ─────────────────────────┐   ┌─ Dépano ─────────────────────────┐
│                                  │   │                                  │
│   Dictez ces chiffres à votre    │   │   Est-ce bien votre aidant       │
│   aidant                         │   │   au téléphone ?                 │
│          482  915                │   │                                  │
│                                  │   │   Un inconnu vous a appelé ?     │
│   Encore valable 4 min 12        │   │   C'est une arnaque. Refusez     │
│                                  │   │   et raccrochez.                 │
│        [ Nouveau code ]          │   │                                  │
│                                  │   │ [ Non, refuser ] [ Oui, accepter]│
└──────────────────────────────────┘   └──────────────────────────────────┘
```

Les trois étapes, Appeler, Dicter et Accepter, restent affichées en haut. « Oui, accepter » reste bloqué 5 secondes, le temps de lire.

Pendant la séance, un bandeau reste au premier plan en haut de l'écran :

```
┌───────────────────────────────────────────────┐
│  ● Aide en cours              [  ARRÊTER  ]   │
└───────────────────────────────────────────────┘
```

Le bandeau peut être déplacé, mais pas fermé. Windows le masque pendant une demande administrateur et sur l'écran verrouillé.

Textes et boutons sont de grande taille. Les messages d'erreur disent quoi faire, sans terme technique, par exemple : « Pas de connexion Internet. Vérifiez que la box est allumée, puis appuyez sur Réessayer. »

### Téléphone de l'aidant

```
┌──────────────────────┐   ┌──────────────────────────────────────────┐
│  Aider quelqu'un     │   │                                          │
│                      │   │                                          │
│  Code                │   │             Écran du PC                  │
│  [ 4 8 2 9 1 5 ]     │   │                                          │
│                      │   │                                          │
│  Mot de passe        │   │                                          │
│  [ ••••••••••• ]     │   ├──────────────────────────────────────────┤
│                      │   │ Clavier Touches Écran 1/2  Plus  Arrêter │
│  [ Se connecter ]    │   └──────────────────────────────────────────┘
└──────────────────────┘
```

Les boutons portent une icône et un mot. Ils sont posés sur la salle, qui s'étend derrière eux ; l'image du PC peut monter au-dessus.

| Geste | Effet |
|---|---|
| Toucher | Clic gauche |
| Toucher deux fois | Double-clic |
| Appui long | Clic droit |
| Appui long puis glisser | Glisser-déposer |
| Glisser un doigt | Déplacer la vue quand elle est zoomée |
| Pincer | Zoomer |
| Glisser deux doigts | Molette |

- **Clavier :** ouvre le clavier du téléphone. Les caractères accentués arrivent tels quels, quelle que soit la disposition du clavier du PC.
- **Touches :** Échap, Tab, Entrée, Suppr, flèches, F1 à F12, Windows, Ctrl, Alt, Maj, Ctrl+Alt+Suppr. Ctrl, Alt, Maj et Windows restent enfoncées jusqu'à la touche suivante.
- **Écran 1/2 :** visible seulement si le PC a plusieurs écrans.
- **Plus :** redémarrer le PC, changer le mot de passe d'aidant.

Le mot de passe est saisi à chaque séance et n'est pas conservé sur le téléphone.

## Architecture

```
Téléphone (Kotlin) ──┐                          ┌── PC (C# / .NET 10)
                     ├──► Cloudflare Worker ◄───┤   service + agent + interface
                     │    mise en relation      │
                     └═══════ WebRTC ═══════════┘
                       direct, ou relais TURN
```

### PC : trois éléments

- **Service Windows** (compte système) : démarre avec le PC et reste inactif. À la demande de l'interface, il obtient un code, vérifie l'aidant et attend l'accord du parent. Après l'accord, il lance l'agent. Il n'écoute sur aucun port réseau et ne contacte le serveur que lorsqu'un code est demandé.
- **Agent** : lancé par le service, avec les droits système, dans la session Windows affichée, seulement pour la durée d'une séance. Il capture l'écran, encode la vidéo, porte la connexion WebRTC et exécute les actions de souris et de clavier. Il suit le bureau actif : bureau normal, demande administrateur, écran verrouillé.
- **Interface** (WPF, droits ordinaires) : affiche le code, la demande d'accord et le bandeau.

Le service et l'interface communiquent par un canal nommé local. Le service n'accepte que l'utilisateur de la session affichée et traite tout ce que l'interface envoie comme non fiable. L'interface peut seulement demander un code, répondre à une demande, arrêter la séance et changer le mot de passe avec l'ancien.

Si l'interface se ferme pendant une séance, le service arrête la séance.

Éléments techniques :

- Capture par DXGI Desktop Duplication, avec repli sur GDI si elle est indisponible.
- Encodage H.264 par Media Foundation, matériel si possible.
- Actions par `SendInput` ; Ctrl+Alt+Suppr par `SendSAS`, autorisé par une stratégie Windows que l'installateur active et que la désinstallation rétablit.
- WebRTC par SIPSorcery, dont la licence est à relire avant intégration.

### Téléphone

Application Kotlin avec Jetpack Compose et la bibliothèque WebRTC pour Android. Elle est installée par fichier APK.

### Serveur

Un Cloudflare Worker avec un Durable Object par code, joint par WebSocket :

- attribue un code libre et associe les deux appareils ;
- transmet leurs messages sans pouvoir lire ni modifier la négociation ;
- fournit aux deux appareils des identifiants TURN valables 2 heures, renouvelés si la séance dure plus longtemps ;
- limite les essais par code et par adresse IP ;
- efface tout à la fin de la séance ou à l'expiration du code.

Seul un PC muni de la clé d'installation peut demander un code. Cette clé est générée au déploiement du serveur et saisie à l'installation du PC. Elle évite que des inconnus consomment le service.

Le serveur utilise l'adresse `workers.dev` fournie par Cloudflare.

## Sécurité

### Vérification mutuelle

Le serveur connaît le code, puisqu'il s'en sert pour associer les appareils. Le code seul ne protège donc pas contre un serveur compromis : le mot de passe d'aidant, que le serveur ne voit jamais, entre lui aussi dans la vérification.

1. Le PC envoie au téléphone le sel de son mot de passe.
2. Le téléphone calcule la clé dérivée du mot de passe avec Argon2id.
3. Les deux appareils exécutent J-PAKE, avec confirmation de clé, sur le code et cette clé dérivée. Cet échange ne permet pas de deviner le mot de passe hors ligne.
4. La clé obtenue chiffre et authentifie en AES-GCM toute la négociation WebRTC, empreintes DTLS comprises. Personne ne peut donc s'intercaler.

J-PAKE et Argon2id proviennent de Bouncy Castle des deux côtés. Aucun algorithme n'est écrit pour le projet.

L'accord n'est demandé au parent qu'après cette vérification. Un faux dépanneur qui obtient le code ne fait donc même pas apparaître la demande.

### Mot de passe d'aidant

- 10 caractères au minimum, défini à l'installation.
- Le PC conserve seulement la clé dérivée et le sel, dans un fichier accessible au seul compte système et aux administrateurs.
- Il se change pendant une séance, depuis le téléphone, pour le PC en cours. Il se change aussi sur le PC avec l'ancien mot de passe.
- En cas d'oubli, il faut relancer l'installateur sur le PC avec des droits administrateur.

### Journal

Le PC garde localement la date, la durée et l'issue des 100 dernières demandes. Il n'enregistre ni image, ni frappe, ni code, ni mot de passe.

## Vidéo et réseau

- La netteté passe avant la fluidité : jusqu'à 20 images par seconde, moins si la connexion est lente.
- Le débit s'adapte entre 300 kbit/s et 4 Mbit/s. La résolution n'est réduite qu'en dernier recours.
- Quand l'écran ne change pas, presque rien n'est envoyé.
- Les actions passent par un canal de données fiable et ordonné.
- La liaison directe est essayée d'abord. Le relais prend la suite si nécessaire, en UDP, TCP ou TLS sur le port 443.

## Erreurs

| Situation | PC des parents | Téléphone |
|---|---|---|
| Pas d'Internet | Vérifier la box, « Réessayer » | Vérifier la connexion |
| Code inconnu ou expiré | « Nouveau code » | Demander un nouveau code |
| Code ou mot de passe erroné | Rien avant le 3e essai, puis nouveau code | Essais restants |
| Refus ou absence de réponse | Retour à l'accueil | « Demande refusée » ou « Pas de réponse » |
| Coupure réseau | « Reconnexion… » | « Reconnexion… », puis fin après 60 s |
| Arrêt imprévu de l'agent | Fin de séance, touches relâchées | Fin de séance, demander un nouveau code |

À chaque fin de séance, toutes les touches et tous les boutons encore enfoncés sont relâchés.

## Coûts Cloudflare

D'après la documentation consultée le 26 décembre 2026 :

- Les Durable Objects avec stockage SQLite sont inclus dans l'offre gratuite, jusqu'à 100 000 requêtes par jour.
- Le relais est gratuit jusqu'à 1 000 Go par mois, puis coûte 0,05 $ par Go.
- À 4 Mbit/s, une heure relayée représente environ 1,8 Go.
- La documentation ne dit pas clairement si une carte bancaire est nécessaire pour activer le relais. À constater lors de la création du compte.

Sources : [tarifs du relais](https://developers.cloudflare.com/realtime/sfu/pricing/), [questions sur le relais](https://developers.cloudflare.com/realtime/turn/faq/), [tarifs des Durable Objects](https://developers.cloudflare.com/durable-objects/platform/pricing/).

## Installation et mises à jour

- L'installateur Windows demande les droits administrateur, la clé d'installation et le mot de passe d'aidant. Il installe le service et place un raccourci « Dépano » sur le bureau.
- L'installateur n'étant pas signé, Windows affiche un avertissement au premier lancement.
- La désinstallation retire le service, les réglages et les données.
- Une mise à jour s'installe avec le nouvel installateur, sur place ou pendant une séance. Elle termine la séance en cours et conserve le mot de passe.

## Ordre de réalisation

1. **Essai du point le plus risqué :** voir et valider une demande administrateur depuis le téléphone, sur un réseau local.
2. Serveur, code et vérification mutuelle.
3. Séance complète : vidéo adaptative, souris, clavier, relais.
4. Écrans définitifs, installateur, gestion des erreurs.

## Vérifications

- **Tests automatiques :** règles du code (durée, usage unique, essais), vérification mutuelle, refus d'une négociation modifiée, conversion des coordonnées et des touches, droits du canal local.
- **Essais sur appareils réels :**
  - demande administrateur, écran verrouillé, Ctrl+Alt+Suppr ;
  - deux écrans et mise à l'échelle de Windows ;
  - téléphone en 4G/5G, passage du Wi-Fi au mobile, relais forcé ;
  - redémarrage du PC : l'ancien code est refusé et l'application s'ouvre à l'ouverture de session.
- **Essai avec un parent :** il lance une séance sans autre aide que la voix.

## Laissé à la réalisation

Organisation du code, format exact des messages, réglages fins de l'encodage, couleurs et icônes.
