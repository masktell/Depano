# Dépano sur PC : un exe à lancer

Dépano pour Windows est un seul fichier, `Depano.exe`, sans installation. Le parent le lance, dicte le code et accepte. L'aidant est au téléphone avec lui pendant tout le dépannage.

## Objectifs

- Aucun droit administrateur pour ouvrir Dépano ni pour tout ce que Windows permet sans eux.
- Droits administrateur obtenus en cours de séance, sur demande de l'aidant et après un « Oui » du parent, sans nouveau code ni nouvel accord.
- Reprise de l'image et des actions dès que le parent a répondu à une demande de Windows.
- Rien ne reste actif une fois Dépano fermé.

## Limites

- Les demandes administrateur de Windows ne sont ni visibles ni utilisables depuis le téléphone : le parent y répond.
- Sur un compte Windows qui n'est pas administrateur, il faut taper le mot de passe d'un administrateur au lieu de cliquer sur « Oui ».
- L'écran verrouillé et Ctrl+Alt+Suppr ne sont pas disponibles depuis le téléphone.
- Après un redémarrage, le parent rouvre Dépano et dicte un nouveau code.

## Déroulement

1. Le parent ouvre `Depano.exe`. Windows ne pose pas de question. Le code s'affiche, sauf la première fois : l'aidant fait d'abord ses réglages.
2. L'aidant saisit le code et son mot de passe. Le parent accepte. L'image arrive sur le téléphone.
3. Si le dépannage l'exige, l'aidant appuie sur **Plus → Passer en administrateur**. Le téléphone affiche : « Demandez à votre proche de cliquer sur Oui. »
4. Le parent clique sur « Oui ». L'image revient et l'aidant agit aussi dans les programmes administrateur, jusqu'à la fin de la séance.
5. « ARRÊTER » sur le PC, « Arrêter » sur le téléphone ou la fermeture de la fenêtre terminent tout, y compris la partie administrateur.

| Situation | Comportement |
|---|---|
| Le parent clique sur « Non » | La séance continue sans ces droits. Le téléphone l'indique et permet de redemander |
| Pas de réponse | Windows abandonne la demande de lui-même : même comportement que « Non » |
| `Depano.exe` lancé par « Exécuter en tant qu'administrateur » | Les droits sont là dès le départ ; « Passer en administrateur » n'apparaît pas |
| Demande administrateur d'un autre programme, ou écran verrouillé | Le téléphone garde la dernière image et affiche « Windows attend une réponse sur le PC ». L'image revient d'elle-même ensuite |
| Clic dans un programme administrateur sans ces droits | Windows l'ignore. Le menu « Plus » propose « Passer en administrateur » |

## Fonctionnement

- **Un seul programme :** `Depano.exe` contient la fenêtre du parent, le bandeau, la liaison avec le serveur et la séance. Il est publié en un fichier, avec .NET inclus, et se lance sans rien demander.
- **Passage en administrateur :** `Depano.exe` se relance lui-même avec la demande de droits de Windows, dans un rôle « agent » sans fenêtre. La fenêtre d'origine garde le code, la liaison avec le serveur et le bouton « ARRÊTER ». L'agent reprend la capture, la vidéo et les actions.
- **Même séance :** l'agent propose au téléphone une nouvelle connexion, par le mécanisme de reprise après coupure. La numérotation des connexions se poursuit. La connexion d'origine n'est fermée qu'une fois l'agent prêt ; un refus ne coupe donc rien.
- **Lien entre la fenêtre et l'agent :** canal nommé local au nom aléatoire, une seule connexion, accès réseau refusé. Chacun vérifie le numéro de processus de l'autre. Si l'un disparaît, l'autre arrête la séance.
- **Demande en cours :** le PC constate qu'il n'a plus accès au bureau affiché et l'indique au téléphone.
- **Fin :** touches et boutons relâchés, agent arrêté, aucun réglage laissé dans Windows. Restent les réglages de l'aidant et le dossier temporaire où .NET extrait ses bibliothèques.

## VPN et réseaux qui bloquent la liaison directe

- La liaison directe est toujours essayée d'abord. Elle passe par la vraie carte réseau du PC, à côté du VPN, sans droits particuliers.
- Sans liaison directe au bout de 4 secondes (2 pendant une reprise), les deux appareils passent par le serveur. Rien n'est affiché ni demandé.
- Chaque appareil ouvre une liaison `/secours/<rôle>/<code>` avec un jeton reçu du serveur, renouvelé à chaque connexion. WebRTC y accède par une adresse locale de l'appareil : l'écran et les actions restent chiffrés de bout en bout.
- Les paquets sont regroupés par 15 ms et précédés de leur taille. Au-delà de 256 Kio en attente, ils sont perdus, comme sur une liaison directe, et le débit baisse.
- Quand Windows change de réseau, par exemple parce qu'un VPN est activé, le PC rouvre aussitôt sa liaison avec le serveur. Sans signe de vie du téléphone pendant 5 secondes, une nouvelle connexion remplace l'ancienne.
- Avec un serveur ou une application plus anciens, seule la liaison directe est disponible.

## Réglages de l'aidant

- L'application du PC s'appelle « Dépano C », celle du téléphone « Dépano S ». `Depano-C.exe` est le même pour tous : il ne contient ni adresse de serveur, ni mot de passe.
- Chaque aidant a son propre serveur, sur son compte Cloudflare gratuit. Son adresse complète (`https://…`, avec un port ou un dossier s'il le faut) se saisit une fois dans chaque application ; un autre hébergeur convient aussi, si le programme du serveur de Dépano y fonctionne. Elle suffit pour demander un code : le serveur limite chaque adresse IP à 10 demandes par minute, et le mot de passe reste nécessaire pour aider quelqu'un.
- À la première ouverture, Dépano C demande l'adresse du serveur et le mot de passe de l'aidant : 10 caractères au moins, saisi deux fois. Aucun code n'est disponible avant.
- « Réglages de l'aidant », dans la fenêtre, permet de changer l'un ou l'autre hors d'une séance. L'alerte et la case à cocher y protègent des arnaques ; le mot de passe actuel n'est pas demandé.
- Une alerte rouge rappelle à chaque fois les arnaques, l'essentiel en gras et surligné : l'aidant remplit la page lui-même sur place, ou répond d'abord au téléphone à plusieurs questions dont lui seul connaît les réponses. Une case à cocher confirme la vérification.
- Une alerte semblable donne la consigne avant d'accepter une prise en main : s'assurer que c'est bien l'aidant au téléphone.
- L'adresse et une empreinte du mot de passe sont gardées dans `%LOCALAPPDATA%\Depano\aidant.json`, propre à l'utilisateur Windows. Supprimer ce fichier ramène à la première ouverture.

- Dans Dépano S, « Mon serveur » enregistre l'adresse d'un serveur existant ou en installe un : l'aidant crée une autorisation sur une page Cloudflare déjà remplie et la colle. Elle sert une fois et n'est pas conservée. Une nouvelle installation met le serveur à jour.

## Apparence sur le téléphone

- Dépano S s'ouvre dans la salle, un peu en retrait, puis s'approche de l'écran en 3 secondes environ. Le code, le mot de passe et l'adresse du serveur se saisissent sur l'écran du PC, qui remonte si le clavier le cache. L'installation d'un serveur neuf, plus longue, a sa propre page.
- L'écran du PC est celui d'un poste de travail dans une salle de supervision : baies dont les voyants clignotent, câbles parcourus de lumière, mur d'images. Ses bordures fines touchent les bords du téléphone en largeur.
- La salle est une image à 360° calculée à l'avance ; seuls les voyants, les câbles et la bordure sont dessinés en direct. Elle ne ralentit donc pas la séance et n'est pas dessinée quand l'écran du PC la cache.
- Zoomer rapproche de l'écran : l'image peut remplir toute la hauteur du téléphone. Dézoomer éloigne et montre la salle ; au relâchement, l'écran reprend sa place.
- Un doigt posé au-dessus ou au-dessous de l'écran fait tourner la salle, sans rien envoyer au PC. Relâché, il ramène face à l'écran.
- Toucher le smartphone posé au pied de l'écran : une main le prend et l'amène devant l'aidant, presque en plein écran, pendant que la salle recule et tourne un peu. Celui des deux qui ne sert pas affiche un écran de veille : le logo de Dépano et des ondes lumineuses.
- Le smartphone tenu en main porte à son tour « Aider un proche » : code du téléphone, mot de passe, « Mon serveur » et « Se connecter », les boutons l'un sous l'autre. L'aide d'un téléphone est à venir : « Se connecter » le dit et n'envoie rien.
- L'ordinateur, en veille, reste visible en haut ; le toucher, ou faire Retour, repose le smartphone.
- La main est un film transparent calculé à l'avance, superposé à la salle. La même scène donne la salle et la main : elles coïncident au moment où le smartphone est saisi.

## Apparence sur le PC

- Fond bleu nuit quadrillé et turquoise, comme le logo, avec de gros textes et un seul choix principal par écran.
- Les coins du bandeau sont droits là où il touche un bord de l'écran ou la barre des tâches, arrondis ailleurs. Ils s'adaptent quand on le déplace.
- Un œil affiche ou cache les caractères de chaque champ de mot de passe, sur le PC et sur le téléphone.
- Le rond rouge du bandeau « Aide en cours » clignote en deux états, sans fondu, pour ne pas envoyer d'images inutiles au téléphone.

## Nouvelles versions

- À l'ouverture, les deux applications demandent à GitHub le numéro de la dernière version publiée du projet. Rien d'autre n'est envoyé.
- Si elle est plus récente, Dépano S l'annonce sur l'écran choisi, ordinateur ou smartphone de la salle. Dépano C l'annonce sous le code, jamais pendant une demande ou une séance.
- « Télécharger » ouvre le navigateur. Seuls les fichiers `Depano-S.apk` et `Depano-C.exe` des versions publiées avec le projet sont proposés. Rien n'est installé ni remplacé tout seul.

## Avertissements de Windows

- L'exe n'est pas signé. S'il vient d'Internet, Windows peut afficher « Windows a protégé votre ordinateur » au premier lancement. Copié par clé USB, il évite en général cet avertissement.
- Le pare-feu peut demander une autorisation au premier lancement. La liaison doit s'établir même si le parent l'annule.

## Projet

- Conservés : `Depano.Seance`, `Depano.Windows`, `Depano.Distance`, la fenêtre du parent, le bandeau, le déroulement d'une séance et l'application du téléphone.
- Retirés : le service Windows, ses réglages protégés, la réouverture après redémarrage et les scripts d'installation. Ctrl+Alt+Suppr disparaît de l'application du téléphone.
- « Redémarrer le PC » reste dans le menu « Plus », avec le message « Il faudra rouvrir Dépano et un nouveau code. »

## Ordre de réalisation

1. **Essai du passage en administrateur**, avec le programme d'essai : « Oui », « Non », puis action dans un programme administrateur. La suite dépend de sa réussite.
2. Exe unique : fenêtre, code, accord, séance, sans service.
3. Passage en administrateur dans l'exe et sur le téléphone.
4. Script de préparation, essais réels et bilan.

## Vérification

| Essai | Attendu |
|---|---|
| Première ouverture | Alerte, adresse du serveur et mot de passe, puis code |
| Changement du mot de passe | Alerte affichée et case à cocher obligatoire ; ensuite, seul le nouveau fonctionne |
| Ouverture sur un compte ordinaire | Aucune question administrateur |
| « Passer en administrateur », puis « Oui » | Image revenue en moins de 5 secondes, sans nouveau code |
| Le même, puis « Non » | La séance continue |
| Installation d'un logiciel | Après chaque « Oui » du parent, image revenue en moins de 2 secondes ; l'aidant termine seul |
| Pare-feu : autorisation annulée | La liaison directe s'établit |
| VPN activé pendant une séance, téléphone en réseau mobile, puis coupé | L'image se fige une dizaine de secondes, puis la séance reprend seule, sans nouveau code |
| VPN activé, puis coupé, sur le même réseau | La séance continue |
| VPN déjà actif avant la séance, téléphone en réseau mobile | La séance s'établit par le serveur |
| « ARRÊTER » pendant la partie administrateur | Plus aucun programme Dépano actif, aucune touche enfoncée |
| Dépano fermé | Aucun programme actif, service ou règle de pare-feu ajouté par Dépano |
